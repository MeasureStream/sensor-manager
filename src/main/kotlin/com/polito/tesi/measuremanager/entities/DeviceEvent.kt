package com.polito.tesi.measuremanager.entities

import jakarta.persistence.*
import java.time.OffsetDateTime

/** Chi ha osservato un evento. Il campo separa anche gli spazi dei codici. */
object EventOrigin {
    /** Dichiarato dal dispositivo sulla FPort 0xA2. */
    const val DEVICE = "device"
    /** Letto dal server nella parola di stato del poll, sul fronte di salita di un bit. */
    const val STATUS = "status"
    /** Osservato dal server: nessun bit lo racconta, ma e' accaduto. */
    const val SERVER = "server"
}

/**
 * Quanto pesa un evento.
 *
 * Non tutto cio' che il server registra e' un problema: una configurazione tornata in passo
 * e' un fatto, e merita di essere raccontata senza il colore dell'allarme. L'interfaccia
 * sceglie da qui, senza conoscere i codici.
 */
object EventSeverity {
    /** E' accaduto, ed e' andato bene. */
    const val INFO = "info"

    /** Richiede attenzione. */
    const val WARNING = "warning"
}

/** I codici degli eventi che il server osserva da se'. Piccolo elenco, per scelta. */
object ServerEventCode {
    /**
     * Il comando inviato non risulta applicato: la CU dichiara un CFG_VER diverso da quello
     * atteso e un CMD_SEQ che non e' quello spedito. Si chiude da solo quando i conti tornano.
     */
    const val CONFIG_NOT_APPLIED = 1

    /** La configurazione e' stata rimandata da sola dopo un riavvio del dispositivo. */
    const val CONFIG_RESTORED = 2

    /** Il ripristino automatico non e' stato fatto: la mappa delle MU non e' piu' la stessa. */
    const val RESTORE_SKIPPED = 3

    /** I conti tornano: il server ha adottato il CFG_VER del dispositivo. */
    const val CONFIG_REALIGNED = 4

    /**
     * Il server ha smesso di rimandare la configurazione: nessun comando entra in opera.
     *
     * E' il guasto in cui il dispositivo misura e trasmette regolarmente ma non riceve nulla.
     * Non e' un rifiuto — quello la CU lo dichiarerebbe con il suo bit di stato — ed e' per
     * questo che merita una riga sua: dice che il problema sta nel canale di discesa, e che
     * dal server non c'e' altro da tentare.
     */
    const val CONFIG_UNDELIVERED = 5

    /**
     * Il server ha imparato con quale CFG_VER la CU chiama una configurazione che conosce:
     * i report di quell'epoca si leggono invece di essere scartati.
     */
    const val CONFIG_ANCHORED = 6
}

/**
 * Un fatto accaduto al dispositivo.
 *
 * Nasce in tre modi, che [origin] distingue: dichiarato dal dispositivo sulla FPort 0xA2,
 * letto dal server nella parola di stato del poll, oppure osservato dal server confrontando
 * cio' che ha inviato con cio' che la CU risponde.
 *
 * Un evento della 0xA2 non ha un rientro e non provoca mai una trasmissione: viaggia con il
 * primo uplink gia' previsto, quindi arriva con un'eta' ([ageRaw]) e non con un istante.
 * L'istante lo ricava il server, e porta con se' l'incertezza della fascia di codifica.
 */
@Entity
@Table(name = "device_event")
class DeviceEvent(
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long = 0,
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "control_unit_id")
        var controlUnit: ControlUnit? = null,
        @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "sensor_id") var sensor: Sensor? = null,
        /**
         * La MU che ha prodotto il fatto.
         *
         * Non si ricava dal sensore: per gli eventi di livello MU — `sensorIndex` 0xFF — il
         * sensore e' nullo proprio li' dove la MU conta. E non si ricava da [source], che e'
         * il Local ID **di allora**: dopo uno spostamento quella coppia risponde il falso.
         */
        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(name = "measurement_unit_id")
        var measurementUnit: MeasurementUnit? = null,
        @Column(name = "received_at", nullable = false)
        var receivedAt: OffsetDateTime = OffsetDateTime.now(),
        /** Uno fra i valori di [EventOrigin]: separa anche gli spazi dei codici. */
        @Column(nullable = false) var origin: String = EventOrigin.DEVICE,
        /** Uno fra i valori di [EventSeverity]: decide il colore, non il significato. */
        @Column(nullable = false) var severity: String = EventSeverity.WARNING,
        @Column(name = "event_seq") var eventSeq: Int? = null,
        /** Local ID della MU che ha generato l'evento; 0 indica la CU stessa. */
        @Column(nullable = false) var source: Int = 0,
        /** 255 (0xFF) quando l'evento riguarda il dispositivo e non un suo canale. */
        @Column(name = "sensor_index", nullable = false) var sensorIndex: Int = 0xFF,
        @Column(nullable = false) var code: Int = 0,
        @Column var param: Int? = null,
        @Column(name = "age_raw") var ageRaw: Int? = null,
        @Column(name = "occurred_at") var occurredAt: OffsetDateTime? = null,
        /** Il passo della fascia di codifica: e' un'incertezza, non un dettaglio. */
        @Column(name = "age_uncertainty_seconds") var ageUncertaintySeconds: Int? = null,
        @Column(columnDefinition = "text") var description: String? = null,
        @Column(name = "acknowledged_at") var acknowledgedAt: OffsetDateTime? = null,
        /**
         * Quante volte il fatto si e' ripetuto mentre l'avviso era aperto.
         *
         * Un evento della 0xA2 non ha rientro: la CU lo rimanda finche' la condizione dura.
         * Invece di una riga per uplink se ne tiene una sola e si conta — cosi' la testata
         * della scheda mostra una notifica per tipo, e quante volte e' tornata resta scritto.
         */
        @Column(nullable = false) var occurrences: Int = 1,
)
