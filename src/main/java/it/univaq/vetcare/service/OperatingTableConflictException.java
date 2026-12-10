package it.univaq.vetcare.service;

/**
 * US-12: Eccezione leggera e disaccoppiata (allineata al pattern Clean Code RF-01)
 * sollevata quando l'Unico Tavolo Operatorio o il chirurgo selezionato risultano
 * già occupati nella fascia oraria richiesta.
 * Il ricalcolo del primo slot libero viene invocato esplicitamente nel blocco catch.
 */
public class OperatingTableConflictException extends RuntimeException {

    private final boolean tableExclusivityConflict;

    public OperatingTableConflictException(String message, boolean tableExclusivityConflict) {
        super(message);
        this.tableExclusivityConflict = tableExclusivityConflict;
    }

    public boolean isTableExclusivityConflict() {
        return tableExclusivityConflict;
    }
}
