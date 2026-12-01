-- L'istantanea di configurazione impara il numero del comando che l'ha prodotta, e il
-- CFG_VER con cui la CU la chiama.
--
-- Il problema che risolve: le istantanee si cercavano per `cfg_version % 256`, cioe' per il
-- byte che viaggia sul filo. Ma CFG_VER ha due autori — la CU lo incrementa a ogni
-- configurazione che applica, il server lo prevede — e dopo un riavvio del dispositivo i due
-- contatori non hanno piu' niente a che vedere l'uno con l'altro: la CU riparte da 0 mentre
-- il server e' a 3098. Il byte basso coincide per caso, e la ricerca finisce su un'istantanea
-- di mesi prima che cita sensori che non esistono piu'. Il report muore con «L'istantanea
-- della configurazione N cita il sensore M, che non esiste piu'».
--
-- CMD_SEQ invece ha **un solo autore**: lo scrive il server nel prologo di blocco e la CU lo
-- restituisce nel poll come comando applicato. E' l'unico numero su cui le due parti sono
-- d'accordo per costruzione, ed e' quello con cui va indirizzata un'istantanea.
--
-- Da qui i due campi:
--   cmd_seq          il comando con cui questa configurazione e' stata spedita;
--   wire_cfg_version il CFG_VER con cui la CU dichiara di avere quella configurazione in
--                    opera, imparato al poll e non calcolato.
-- Entrambi ammettono NULL: nelle istantanee scritte prima non si sa, e «non si sa» deve
-- restare distinguibile da zero. Chi legge ricade sul confronto modulo 256 di prima.
ALTER TABLE public.config_snapshot
    ADD COLUMN cmd_seq          integer,
    ADD COLUMN wire_cfg_version integer;

-- «Quale configurazione ho spedito con il comando N?», la domanda dell'ancoraggio.
CREATE INDEX idx_config_snapshot_cmd_seq
    ON public.config_snapshot (control_unit_id, cmd_seq);

-- «Quale configurazione la CU chiama CFG_VER N?», la domanda della decodifica di un report.
-- Non e' unico: la stessa CU, dopo due riavvii, puo' avere chiamato 2 due configurazioni
-- diverse. Chi legge prende la piu' recente, che e' l'unica in opera.
CREATE INDEX idx_config_snapshot_wire
    ON public.config_snapshot (control_unit_id, wire_cfg_version);

-- Il reinvio automatico smette di insistere quando il dispositivo non sente.
--
-- `onConfigDivergence` rimanda la configurazione a ogni episodio di disallineamento. Se il
-- canale di discesa non consegna — nel guasto del 1 dicembre 2026 la CU non riceveva nemmeno
-- i downlink MAC della rete — ogni tentativo aggiunge due comandi e due CFG_VER che la CU non
-- vedra' mai, allontanando la condizione che permetterebbe al server di riallinearsi. Questi
-- due campi dicono se qualcosa si e' mosso dall'ultimo tentativo.
ALTER TABLE public.control_unit
    ADD COLUMN applied_cmd_seq_at_resend integer,
    ADD COLUMN config_resend_attempts    integer NOT NULL DEFAULT 0;
