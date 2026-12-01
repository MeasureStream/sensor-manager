package com.polito.tesi.measuremanager.entities

import jakarta.persistence.*
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.OffsetDateTime

/**
 * La configurazione di una CU al momento in cui CFG_VER e' stato incrementato.
 *
 * E' l'«epoca» del protocollo: un report che arriva con un CFG_VER vecchio non e'
 * indecodificabile, e' semplicemente scritto secondo un'altra mappa degli slot. Conservare
 * quella mappa trasforma un report scartato in un report letto.
 *
 * Perche' quella trasformazione avvenga, pero', l'epoca va **indirizzata** con un numero su
 * cui server e dispositivo sono d'accordo, e [cfgVersion] non lo e': lo incrementano in due,
 * e dopo un riavvio del dispositivo le due numerazioni divergono. Lo e' [cmdSeq], che ha un
 * solo autore. Da qui i due campi in coda, e il commento di `V26__config_snapshot_cmd_seq`.
 */
@Entity
@Table(
        name = "config_snapshot",
        uniqueConstraints =
                [
                        UniqueConstraint(
                                name = "config_snapshot_unique",
                                columnNames = ["control_unit_id", "cfg_version"]
                        )]
)
class ConfigSnapshot(
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long = 0,
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "control_unit_id", nullable = false)
        var controlUnit: ControlUnit,
        @Column(name = "cfg_version", nullable = false) var cfgVersion: Long = 0,
        /**
         * Il CMD_SEQ del comando con cui questa configurazione e' stata spedita.
         *
         * E' la chiave vera dell'istantanea: il server lo scrive nel prologo di blocco, la CU
         * lo restituisce nel poll come comando applicato. Null nelle istantanee scritte prima
         * che il campo esistesse, e nelle poche prodotte da un incremento di CFG_VER che non
         * corrisponde a un comando nuovo.
         */
        @Column(name = "cmd_seq") var cmdSeq: Int? = null,
        /**
         * Il CFG_VER con cui la **CU** chiama questa configurazione, imparato dal poll.
         *
         * Non si calcola: si impara. La CU dichiara «CFG_VER 2, comando applicato 202» e da
         * quel momento i report con CFG_VER 2 si leggono con l'istantanea del comando 202,
         * qualunque numero le abbia dato il server. Null finche' la CU non l'ha detto.
         */
        @Column(name = "wire_cfg_version") var wireCfgVersion: Int? = null,
        @Column(name = "taken_at", nullable = false) var takenAt: OffsetDateTime = OffsetDateTime.now(),
        @JdbcTypeCode(SqlTypes.JSON)
        @Column(nullable = false, columnDefinition = "jsonb")
        var content: Map<String, Any?> = emptyMap(),
) {
    /** Gli slot dell'istantanea, nell'ordine globale in cui viaggiano sul filo. */
    @Suppress("UNCHECKED_CAST")
    val slots: List<Map<String, Any?>>
        get() = (content["slots"] as? List<Map<String, Any?>>) ?: emptyList()
}
