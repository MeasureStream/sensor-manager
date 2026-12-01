package com.polito.tesi.measuremanager.unitTests.template

import com.polito.tesi.measuremanager.entities.ConfigSnapshot
import com.polito.tesi.measuremanager.entities.ControlUnit
import com.polito.tesi.measuremanager.repositories.ConfigSnapshotRepository
import com.polito.tesi.measuremanager.template.ConfigSnapshotService
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * L'istantanea di configurazione indirizzata con il numero del comando.
 *
 * Il guasto che queste prove descrivono e' quello del 1 dicembre 2026 sulla CU cu-0001001: il
 * dispositivo misurava, trasmetteva e dichiarava con precisione cosa aveva in opera — «CFG_VER
 * 2, ultimo comando applicato 202» — e il server buttava ogni suo report. Non per mancanza di
 * informazione: il comando 202 era partito da lui e la sua configurazione era fotografata.
 * Mancava il modo di andarla a prendere, perche' le istantanee si cercavano per
 * `cfg_version % 256` e il contatore del server era arrivato a 3098, mentre quello della CU
 * era ripartito da zero all'ultimo riavvio. Il 2 finiva su un'istantanea di mesi prima.
 *
 * CFG_VER ha due autori, CMD_SEQ uno solo: e' questa asimmetria che decide quale dei due puo'
 * fare da chiave.
 */
class ConfigSnapshotServiceTest {

    private val snapshots = mockk<ConfigSnapshotRepository>(relaxed = true)
    private val service = ConfigSnapshotService(snapshots)

    private fun cu(configVersion: Long, cmdSeq: Int) =
            ControlUnit().apply {
                id = 42L
                devEui = 111L
                deviceId = "cu-0001001"
                name = "CU di prova"
                this.configVersion = configVersion
                this.cmdSeq = cmdSeq
            }

    @Test
    fun `l'istantanea nasce con il comando che l'ha spedita`() {
        val cu = cu(configVersion = 3098, cmdSeq = 202)
        val salvata = slot<ConfigSnapshot>()
        every { snapshots.save(capture(salvata)) } answers { firstArg() }

        service.take(cu)

        assertEquals(3098L, salvata.captured.cfgVersion)
        assertEquals(202, salvata.captured.cmdSeq, "il comando con cui la configurazione e' partita")
        assertNull(salvata.captured.wireCfgVersion, "come la chiama la CU non si sa ancora: lo dira' lei")
    }

    @Test
    fun `senza nessun comando spedito l'istantanea non porta un comando zero`() {
        // cmdSeq 0 significa «il server non ne ha mai inviati», non «comando numero 0»: un
        // comando inventato renderebbe ancorabile un'istantanea che nessuno ha mai spedito.
        val salvata = slot<ConfigSnapshot>()
        every { snapshots.save(capture(salvata)) } answers { firstArg() }

        service.take(cu(configVersion = 1, cmdSeq = 0))

        assertNull(salvata.captured.cmdSeq)
    }

    @Test
    fun `il poll insegna al server con quale CFG_VER la CU chiama una configurazione nota`() {
        val cu = cu(configVersion = 3098, cmdSeq = 211)
        // La configurazione del comando 202: l'ultima che la CU ha davvero ricevuto.
        val istantanea = ConfigSnapshot(controlUnit = cu, cfgVersion = 3094, cmdSeq = 202)
        every { snapshots.findByControlUnit_IdAndCmdSeqOrderByCfgVersionDesc(42L, 202) } returns
                listOf(istantanea)
        every { snapshots.save(any<ConfigSnapshot>()) } answers { firstArg() }

        val ancorata = service.anchor(controlUnitId = 42L, appliedCmdSeq = 202, wireVersion = 2)

        assertEquals(3094L, ancorata?.cfgVersion)
        assertEquals(2, istantanea.wireCfgVersion, "da adesso il CFG_VER 2 della CU ha un indirizzo")
        verify(exactly = 1) { snapshots.save(istantanea) }
    }

    @Test
    fun `un comando senza istantanea non si ancora`() {
        // I comandi di trasmissione e di sola elaborazione non incrementano CFG_VER, quindi
        // non lasciano un'istantanea: se la CU dichiara uno di quelli, non c'e' niente da
        // imparare e si resta al ripiego.
        every { snapshots.findByControlUnit_IdAndCmdSeqOrderByCfgVersionDesc(42L, 207) } returns
                emptyList()

        assertNull(service.anchor(controlUnitId = 42L, appliedCmdSeq = 207, wireVersion = 2))
        verify(exactly = 0) { snapshots.save(any<ConfigSnapshot>()) }
    }

    @Test
    fun `un riavvio in piu' sposta l'ancora, senza scriverla due volte`() {
        val cu = cu(configVersion = 3098, cmdSeq = 211)
        val istantanea =
                ConfigSnapshot(controlUnit = cu, cfgVersion = 3094, cmdSeq = 202, wireCfgVersion = 2)
        every { snapshots.findByControlUnit_IdAndCmdSeqOrderByCfgVersionDesc(42L, 202) } returns
                listOf(istantanea)
        every { snapshots.save(any<ConfigSnapshot>()) } answers { firstArg() }

        // Lo stesso numero di prima: niente da aggiornare, nessuna scrittura.
        service.anchor(42L, 202, 2)
        verify(exactly = 0) { snapshots.save(any<ConfigSnapshot>()) }

        // Dopo un altro riavvio la CU chiama la stessa configurazione con un numero nuovo.
        service.anchor(42L, 202, 1)
        assertEquals(1, istantanea.wireCfgVersion)
        verify(exactly = 1) { snapshots.save(istantanea) }
    }

    @Test
    fun `il CFG_VER dichiarato dalla CU vince sulla coincidenza del byte basso`() {
        /*
         * Il caso del campo, in una prova sola. La CU dichiara CFG_VER 2. Esistono due
         * candidate:
         *  - una di mesi prima, cfg_version 2, che il confronto modulo 256 trova e che cita
         *    sensori smontati da tempo;
         *  - quella del comando 202, cfg_version 3094, che la CU ha dichiarato di avere in
         *    opera e che il server ha ancorato al numero 2.
         * Prima di questa correzione vinceva la prima e il report moriva. Adesso vince quella
         * dichiarata, perche' un numero detto dal dispositivo batte un numero dedotto dal
         * server.
         */
        val cu = cu(configVersion = 3098, cmdSeq = 211)
        val anticaggine = ConfigSnapshot(controlUnit = cu, cfgVersion = 2, cmdSeq = 2)
        val giusta =
                ConfigSnapshot(controlUnit = cu, cfgVersion = 3094, cmdSeq = 202, wireCfgVersion = 2)

        every { snapshots.findByControlUnit_IdAndWireCfgVersionOrderByCfgVersionDesc(42L, 2) } returns
                listOf(giusta)
        every { snapshots.findByWireVersion(42L, 2L) } returns listOf(anticaggine)

        assertEquals(3094L, service.forWireVersion(42L, 2)?.cfgVersion)
    }

    @Test
    fun `senza ancoraggio resta il confronto modulo 256`() {
        // Le istantanee scritte prima della V26 non hanno l'ancora: il ripiego di allora deve
        // continuare a funzionare, altrimenti la correzione farebbe perdere i report che il
        // server leggeva.
        val cu = cu(configVersion = 266, cmdSeq = 11)
        val vecchiaManiera = ConfigSnapshot(controlUnit = cu, cfgVersion = 258, cmdSeq = null)
        every { snapshots.findByControlUnit_IdAndWireCfgVersionOrderByCfgVersionDesc(42L, 2) } returns
                emptyList()
        every { snapshots.findByWireVersion(42L, 2L) } returns listOf(vecchiaManiera)

        assertEquals(258L, service.forWireVersion(42L, 2)?.cfgVersion)
    }

    @Test
    fun `un CFG_VER che nessuna istantanea descrive resta sconosciuto`() {
        every { snapshots.findByControlUnit_IdAndWireCfgVersionOrderByCfgVersionDesc(42L, 7) } returns
                emptyList()
        every { snapshots.findByWireVersion(42L, 7L) } returns emptyList()

        assertNull(service.forWireVersion(42L, 7))
    }
}
