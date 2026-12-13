package it.univaq.vetcare.service;

import it.univaq.vetcare.model.ImpactedAppointmentProposal;
import it.univaq.vetcare.model.Veterinarian;

import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * US-14 (Sub-Task US14-1): Formattatore del bollettino operativo di segreteria
 * generato al completamento della riprogrammazione guidata post-urgenza.
 */
public class ReschedulingSummaryFormatter {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    public String formatSecretaryBulletin(List<ImpactedAppointmentProposal> appliedProposals) {
        if (appliedProposals == null || appliedProposals.isEmpty()) {
            return "Nessun appuntamento compromesso da riprogrammare.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("=== RIEPILOGO RIPROGRAMMAZIONE GUIDATA URGENZE (")
          .append(appliedProposals.size())
          .append(" APPUNTAMENTI SPOSTATI) ===\n");
        int idx = 1;
        for (ImpactedAppointmentProposal p : appliedProposals) {
            String origVet = Veterinarian.fromId(p.getOriginalVetId()).getFullName();
            String newVet = Veterinarian.fromId(p.getProposedVetId()).getFullName();
            sb.append(idx++).append(". Paziente: ").append(p.getAnimalName())
              .append(" | ").append(p.getDescriptionLabel()).append("\n")
              .append("   Prima: ").append(p.getOriginalStart().format(DT_FMT))
              .append("-").append(p.getOriginalEnd().format(TIME_FMT))
              .append(" con ").append(origVet).append("\n")
              .append("   Dopo:  ").append(p.getProposedStart().format(DT_FMT))
              .append("-").append(p.getProposedEnd().format(TIME_FMT))
              .append(" con ").append(newVet)
              .append(" [").append(p.getStrategyDescription()).append("]\n");
        }
        return sb.toString();
    }
}
