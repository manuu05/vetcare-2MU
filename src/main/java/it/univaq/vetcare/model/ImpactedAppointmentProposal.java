package it.univaq.vetcare.model;

import java.time.LocalDateTime;

/**
 * US-14: Proposta deterministica di riprogrammazione guidata per un appuntamento
 * (visita ambulatoriale ordinaria o chirurgia programmata) compromesso da un'Urgenza Codice Rosso.
 */
public class ImpactedAppointmentProposal {

    public enum RecordSource {
        CLINIC_VISIT,
        SURGICAL_TABLE
    }

    private final RecordSource source;
    private final int recordId;
    private final int animalId;
    private final String animalName;
    private final String descriptionLabel;
    private final int originalVetId;
    private final LocalDateTime originalStart;
    private final LocalDateTime originalEnd;
    private final int proposedVetId;
    private final LocalDateTime proposedStart;
    private final LocalDateTime proposedEnd;
    private final String strategyDescription;

    public ImpactedAppointmentProposal(RecordSource source,
                                       int recordId,
                                       int animalId,
                                       String animalName,
                                       String descriptionLabel,
                                       int originalVetId,
                                       LocalDateTime originalStart,
                                       LocalDateTime originalEnd,
                                       int proposedVetId,
                                       LocalDateTime proposedStart,
                                       LocalDateTime proposedEnd,
                                       String strategyDescription) {
        this.source = source;
        this.recordId = recordId;
        this.animalId = animalId;
        this.animalName = animalName;
        this.descriptionLabel = descriptionLabel;
        this.originalVetId = originalVetId;
        this.originalStart = originalStart;
        this.originalEnd = originalEnd;
        this.proposedVetId = proposedVetId;
        this.proposedStart = proposedStart;
        this.proposedEnd = proposedEnd;
        this.strategyDescription = strategyDescription;
    }

    public RecordSource getSource() {
        return source;
    }

    public int getRecordId() {
        return recordId;
    }

    public int getAnimalId() {
        return animalId;
    }

    public String getAnimalName() {
        return animalName;
    }

    public String getDescriptionLabel() {
        return descriptionLabel;
    }

    public int getOriginalVetId() {
        return originalVetId;
    }

    public LocalDateTime getOriginalStart() {
        return originalStart;
    }

    public LocalDateTime getOriginalEnd() {
        return originalEnd;
    }

    public int getProposedVetId() {
        return proposedVetId;
    }

    public LocalDateTime getProposedStart() {
        return proposedStart;
    }

    public LocalDateTime getProposedEnd() {
        return proposedEnd;
    }

    public String getStrategyDescription() {
        return strategyDescription;
    }

    public boolean isReassignedToColleague() {
        return originalVetId != proposedVetId;
    }
}
