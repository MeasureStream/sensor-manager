package com.polito.tesi.measuremanager.template

import com.polito.tesi.measuremanager.entities.ConfigSnapshot
import com.polito.tesi.measuremanager.entities.ControlUnit
import com.polito.tesi.measuremanager.repositories.ConfigSnapshotRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Istantanee di configurazione: cosa era attivo quando CFG_VER valeva N.
 *
 * Il protocollo dice che un report va letto con la configurazione dichiarata dal suo
 * CFG_VER. Finora il server conosceva solo quella corrente, quindi un report in ritardo di
 * una configurazione non era leggibile. Con l'istantanea lo diventa.
 */
@Service
class ConfigSnapshotService(
        private val snapshots: ConfigSnapshotRepository,
) {
    private val logger = LoggerFactory.getLogger(ConfigSnapshotService::class.java)

    /**
     * Fotografa la configurazione corrente e la lega al CFG_VER appena raggiunto.
     * Va chiamata **dopo** aver incrementato il contatore e prima di inviare il comando.
     */
    @Transactional
    fun take(cu: ControlUnit): ConfigSnapshot {
        var globalIndex = 0
        val slots =
                cu.measurementUnits.sortedBy { it.localId }.flatMap { mu ->
                    mu.sensors.sortedBy { it.sensorIndex }.map { sensor ->
                        mapOf(
                                "globalIndex" to globalIndex++,
                                "localId" to mu.localId,
                                "sensorId" to sensor.id,
                                "sensorIndex" to sensor.sensorIndex,
                                "modelName" to sensor.modelName,
                                "configurationMeasure" to sensor.configurationMeasure,
                                // L'indice di scala che viaggia davvero sul filo. Stava in
                                // `samplingPeriod`, che pero' nessuno scrive piu' da quando
                                // la configurazione passa per `samplingF`: l'istantanea
                                // registrava zero per tutti.
                                "samplingPeriod" to sensor.samplingF.toInt(),
                                /*
                                 * Se lo slot occupava posto nel report di quella
                                 * configurazione. Un sensore spento non ne occupa — lo dice
                                 * lo pseudocodice di decodifica della 0x30, «se il sensore e'
                                 * attivo (Sampl. T diverso da 0)» — e senza questo campo un
                                 * report in ritardo verrebbe letto con una mappa degli slot
                                 * piu' lunga di quella con cui e' stato prodotto.
                                 *
                                 * Nelle istantanee scritte prima di questo campo il valore
                                 * manca: chi legge lo interpreta come «attivo», che e' il
                                 * comportamento di allora.
                                 */
                                "active" to (sensor.samplingF.toInt() != 0),
                        )
                    }
                }

        val snapshot =
                ConfigSnapshot(
                        controlUnit = cu,
                        cfgVersion = cu.configVersion,
                        // Il comando con cui questa configurazione e' partita. Zero significa
                        // «il server non ne ha mai spediti», non «comando 0»: resta null,
                        // perche' un'istantanea senza comando non e' indirizzabile.
                        cmdSeq = cu.cmdSeq.takeIf { it != 0 },
                        content = mapOf("slots" to slots),
                )
        logger.info("CU {}: istantanea della configurazione {} (comando {}) con {} slot",
                cu.id, cu.configVersion, cu.cmdSeq, slots.size)
        return snapshots.save(snapshot)
    }

    /**
     * Impara con quale CFG_VER la CU chiama la configurazione del comando che dichiara
     * applicato, e lo scrive sull'istantanea di quel comando.
     *
     * E' il passo che chiude il guasto del 1 dicembre 2026. La CU diceva «CFG_VER 2, comando
     * applicato 202»: due informazioni vere e sufficienti, perche' il comando 202 e' uno dei
     * nostri e la sua configurazione e' fotografata. Mancava solo la frase che le lega. Senza,
     * il server cercava il 2 fra i resti del proprio contatore — arrivato a 3098 — e lo
     * trovava in un'istantanea di mesi prima, che citava sensori smontati: report scartato,
     * misure buone perse.
     *
     * Non ci sono invenzioni qui: ogni numero e' dichiarato da chi lo ha scritto. Se il
     * comando non e' fra quelli fotografati, non si impara niente e resta il ripiego.
     *
     * @return l'istantanea ancorata, oppure null se quel comando non ne ha una.
     */
    @Transactional
    fun anchor(controlUnitId: Long, appliedCmdSeq: Int, wireVersion: Int): ConfigSnapshot? {
        val snapshot =
                snapshots
                        .findByControlUnit_IdAndCmdSeqOrderByCfgVersionDesc(controlUnitId, appliedCmdSeq)
                        .firstOrNull()
                        ?: run {
                            logger.debug(
                                    "CU {}: il comando {} dichiarato applicato non ha un'istantanea, niente da ancorare",
                                    controlUnitId,
                                    appliedCmdSeq,
                            )
                            return null
                        }

        if (snapshot.wireCfgVersion == wireVersion) return snapshot

        val prima = snapshot.wireCfgVersion
        snapshot.wireCfgVersion = wireVersion
        snapshots.save(snapshot)
        logger.info(
                "CU {}: la configurazione {} (comando {}) e' il CFG_VER {} del dispositivo{}",
                controlUnitId,
                snapshot.cfgVersion,
                appliedCmdSeq,
                wireVersion,
                prima?.let { ", che prima chiamava $it" } ?: "",
        )
        return snapshot
    }

    /**
     * L'istantanea che corrisponde al CFG_VER dichiarato da un report, se esiste.
     *
     * Due strade, in quest'ordine, e l'ordine e' il punto: prima quello che il dispositivo ha
     * **dichiarato** ([anchor]), poi quello che il server puo' soltanto **dedurre** dal
     * proprio contatore. La deduzione vale finche' le due numerazioni camminano insieme; un
     * riavvio del dispositivo le separa, e da quel momento e' una coincidenza di byte bassi.
     */
    fun forWireVersion(controlUnitId: Long, wireVersion: Int): ConfigSnapshot? =
            snapshots
                    .findByControlUnit_IdAndWireCfgVersionOrderByCfgVersionDesc(controlUnitId, wireVersion)
                    .firstOrNull()
                    ?: snapshots.findByWireVersion(controlUnitId, wireVersion.toLong()).firstOrNull()

    fun history(controlUnitId: Long): List<ConfigSnapshot> =
            snapshots.findTop20ByControlUnit_IdOrderByCfgVersionDesc(controlUnitId)
}
