package it.univaq.vetcare.model;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * US-12 & US-13: Intervento chirurgico pianificato o d'urgenza Codice Rosso
 * sull'Unico Tavolo Operatorio condiviso dell'ambulatorio VetCare.
 */
public class SurgicalBooking {

    private Integer id;
    private Integer animalId;
    private String animalName;
    private int veterinarianId;
    private String procedureName;
    private LocalDateTime startDateTime;
    private LocalDateTime endDateTime;
    private boolean emergencyCodeRed;
    private String clinicalNotes;
    private String status;

    public SurgicalBooking(Integer id,
                           Integer animalId,
                           String animalName,
                           int veterinarianId,
                           String procedureName,
                           LocalDateTime startDateTime,
                           LocalDateTime endDateTime,
                           boolean emergencyCodeRed,
                           String clinicalNotes,
                           String status) {
        if (startDateTime == null || endDateTime == null || !endDateTime.isAfter(startDateTime)) {
            throw new IllegalArgumentException("Intervallo temporale sala operatoria non valido.");
        }
        this.id = id;
        this.animalId = animalId;
        this.animalName = animalName;
        this.veterinarianId = veterinarianId;
        this.procedureName = procedureName;
        this.startDateTime = startDateTime;
        this.endDateTime = endDateTime;
        this.emergencyCodeRed = emergencyCodeRed;
        this.clinicalNotes = clinicalNotes;
        this.status = status != null ? status : (emergencyCodeRed ? "URGENZA_CODICE_ROSSO" : "PRENOTATO");
    }

    public SurgicalBooking(Integer animalId,
                           int veterinarianId,
                           String procedureName,
                           LocalDateTime startDateTime,
                           int durationMinutes,
                           boolean emergencyCodeRed,
                           String clinicalNotes) {
        this(null, animalId, null, veterinarianId, procedureName,
                startDateTime, startDateTime.plusMinutes(durationMinutes),
                emergencyCodeRed, clinicalNotes,
                emergencyCodeRed ? "URGENZA_CODICE_ROSSO" : "PRENOTATO");
    }

    /**
     * Verifica sovrapposizione su intervalli semi-aperti [start, end).
     */
    public boolean overlapsWith(LocalDateTime otherStart, LocalDateTime otherEnd) {
        return this.startDateTime.isBefore(otherEnd) && otherStart.isBefore(this.endDateTime);
    }

    public boolean isOccupyingTable() {
        return !"ANNULLATO".equalsIgnoreCase(status) && !"IMPATTATO_DA_URGENZA".equalsIgnoreCase(status);
    }

    public int getDurationMinutes() {
        return (int) Duration.between(startDateTime, endDateTime).toMinutes();
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Integer getAnimalId() {
        return animalId;
    }

    public String getAnimalName() {
        return animalName;
    }

    public void setAnimalName(String animalName) {
        this.animalName = animalName;
    }

    public int getVeterinarianId() {
        return veterinarianId;
    }

    public String getProcedureName() {
        return procedureName;
    }

    public LocalDateTime getStartDateTime() {
        return startDateTime;
    }

    public LocalDateTime getEndDateTime() {
        return endDateTime;
    }

    public boolean isEmergencyCodeRed() {
        return emergencyCodeRed;
    }

    public String getClinicalNotes() {
        return clinicalNotes;
    }

    public String getStatus() {
        return status;
    }
}
