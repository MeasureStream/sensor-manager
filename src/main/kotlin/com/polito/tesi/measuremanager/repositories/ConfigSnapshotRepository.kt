package com.polito.tesi.measuremanager.repositories

import com.polito.tesi.measuremanager.entities.ConfigSnapshot
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository

@Repository
interface ConfigSnapshotRepository : JpaRepository<ConfigSnapshot, Long> {

    /**
     * L'istantanea di una CU il cui CFG_VER, ridotto al byte che viaggia sul filo, coincide
     * con quello dichiarato dal report. Se il contatore ha superato 255 piu' volte possono
     * esistere piu' candidate: si prende la piu' recente, che e' l'unica plausibile.
     *
     * E' il ripiego, non la strada principale: vale finche' i due contatori sono allineati,
     * e dopo un riavvio del dispositivo non lo sono piu'. La strada principale e'
     * [findAnchoredTo], che usa un numero dichiarato invece di uno dedotto.
     */
    @Query(
            """
            select s from ConfigSnapshot s
            where s.controlUnit.id = :controlUnitId and mod(s.cfgVersion, 256) = :wireVersion
            order by s.cfgVersion desc
            """
    )
    fun findByWireVersion(controlUnitId: Long, wireVersion: Long): List<ConfigSnapshot>

    /**
     * L'istantanea che la CU chiama con questo CFG_VER, perche' l'ha dichiarato lei.
     *
     * Piu' di una se il dispositivo si e' riavviato piu' volte e ha riusato lo stesso numero
     * per configurazioni diverse: si prende la piu' recente, che e' quella in opera.
     */
    fun findByControlUnit_IdAndWireCfgVersionOrderByCfgVersionDesc(
            controlUnitId: Long,
            wireCfgVersion: Int,
    ): List<ConfigSnapshot>

    /**
     * L'istantanea spedita con un dato comando. CMD_SEQ viaggia su un byte e torna a zero
     * dopo 255, quindi anche qui la piu' recente e' quella giusta.
     */
    fun findByControlUnit_IdAndCmdSeqOrderByCfgVersionDesc(
            controlUnitId: Long,
            cmdSeq: Int,
    ): List<ConfigSnapshot>

    fun findTop20ByControlUnit_IdOrderByCfgVersionDesc(controlUnitId: Long): List<ConfigSnapshot>
}
