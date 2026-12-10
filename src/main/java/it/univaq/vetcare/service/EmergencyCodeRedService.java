package it.univaq.vetcare.service;

import it.univaq.vetcare.dao.AppointmentDAO;
import it.univaq.vetcare.dao.OperatingTableBookingDAO;
import it.univaq.vetcare.model.ClinicAppointment;
import it.univaq.vetcare.model.ImpactedAppointmentProposal;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.Veterinarian;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * US-13 & US-14 (Sub-Task US13-1 - Mob Programming):
 * - US-13: Inserimento immediato di Urgenze Codice Rosso (es. animale investito) con prelazione
 *   assoluta sull'Unico Tavolo Operatorio e sul Veterinario di turno.
 * - US-14: Rilevamento automatico di tutti gli appuntamenti compromessi dall'urgenza e calcolo
 *   deterministico della riprogrammazione guidata a 1-click (collega libero nello stesso orario
 *   oppure primo slot libero successivo nella giornata o nel giorno seguente).
 */
public class EmergencyCodeRedService {

    private static final LocalTime DAY_OPEN = LocalTime.of(9, 0);
    private static final LocalTime DAY_CLOSE = LocalTime.of(19, 30);

    private final OperatingTableBookingDAO tableBookingDAO;
    private final AppointmentDAO appointmentDAO;

    public EmergencyCodeRedService(OperatingTableBookingDAO tableBookingDAO,
                                   AppointmentDAO appointmentDAO) {
        this.tableBookingDAO = tableBookingDAO;
        this.appointmentDAO = appointmentDAO;
    }

    /**
     * US-13: Registra un'Urgenza Codice Rosso assegnando immediatamente il Tavolo Operatorio Unico
     * e il Veterinario di turno, marcando in modo atomico eventuali chirurgie o visite travolte.
     */
    public synchronized SurgicalBooking activateCodeRedEmergency(int animalId,
                                                                 int dutyVeterinarianId,
                                                                 String emergencyProcedure,
                                                                 LocalDateTime arrivalDateTime,
                                                                 int estimatedDurationMinutes,
                                                                 String triageNotes) {
        if (animalId <= 0) {
            throw new ValidationException("Selezionare un paziente valido per l'Urgenza Codice Rosso.");
        }
        Veterinarian.fromId(dutyVeterinarianId);
        if (emergencyProcedure == null || emergencyProcedure.trim().isEmpty()) {
            throw new ValidationException("Specificare la descrizione dell'intervento d'urgenza.");
        }
        if (arrivalDateTime == null) {
            throw new ValidationException("Indicare l'orario di ingresso dell'urgenza.");
        }
        if (estimatedDurationMinutes < 15 || estimatedDurationMinutes > 360) {
            throw new ValidationException("La durata stimata dell'urgenza deve essere compresa tra 15 e 360 minuti.");
        }

        LocalDateTime emergencyEnd = arrivalDateTime.plusMinutes(estimatedDurationMinutes);
        LocalDate day = arrivalDateTime.toLocalDate();

        List<Integer> impactedSurgeryIds = tableBookingDAO.findByDay(day).stream()
                .filter(SurgicalBooking::isOccupyingTable)
                .filter(s -> s.overlapsWith(arrivalDateTime, emergencyEnd))
                .map(SurgicalBooking::getId)
                .collect(Collectors.toList());

        List<Integer> impactedVisitIds = appointmentDAO.findByDay(day).stream()
                .filter(v -> !"IMPATTATO_DA_URGENZA".equalsIgnoreCase(v.getStatus())
                        && !"ANNULLATO".equalsIgnoreCase(v.getStatus()))
                .filter(v -> v.getVeterinarianId() == dutyVeterinarianId)
                .filter(v -> v.overlapsWith(arrivalDateTime, emergencyEnd))
                .map(ClinicAppointment::getId)
                .collect(Collectors.toList());

        SurgicalBooking emergency = new SurgicalBooking(
                animalId,
                dutyVeterinarianId,
                "[CODICE ROSSO] " + emergencyProcedure.trim(),
                arrivalDateTime,
                estimatedDurationMinutes,
                true,
                triageNotes
        );
        return tableBookingDAO.insertEmergencyAndPreemptConflicts(emergency, impactedSurgeryIds, impactedVisitIds);
    }

    /**
     * US-14: Identifica tutti gli appuntamenti compromessi nella data indicata e calcola per ciascuno
     * una proposta di riprogrammazione senza sovrapposizioni reciproche (simulazione sequenziale).
     */
    public List<ImpactedAppointmentProposal> computeGuidedReschedulingProposals(LocalDate targetDate) {
        List<ClinicAppointment> impactedVisits = tableBookingDAO.findImpactedClinicVisits(targetDate);
        List<SurgicalBooking> impactedSurgeries = tableBookingDAO.findImpactedSurgeries(targetDate);

        if (impactedVisits.isEmpty() && impactedSurgeries.isEmpty()) {
            return new ArrayList<>();
        }

        // Carica lo stato occupato attuale (inclusi i 3 giorni successivi per eventuale rollover)
        List<SurgicalBooking> occupiedTable = new ArrayList<>();
        for (SurgicalBooking b : tableBookingDAO.findByDateRange(targetDate, targetDate.plusDays(3))) {
            if (b.isOccupyingTable()) {
                occupiedTable.add(b);
            }
        }
        List<ClinicAppointment> occupiedVisits = new ArrayList<>();
        for (ClinicAppointment c : appointmentDAO.findByDateRange(targetDate, targetDate.plusDays(3))) {
            if (!"IMPATTATO_DA_URGENZA".equalsIgnoreCase(c.getStatus())
                    && !"ANNULLATO".equalsIgnoreCase(c.getStatus())) {
                occupiedVisits.add(c);
            }
        }

        List<ImpactedAppointmentProposal> proposals = new ArrayList<>();

        // 1. Riprogrammazione Visite Ambulatoriali Ordinarie
        for (ClinicAppointment v : impactedVisits) {
            int duration = (int) Duration.between(v.getStartDateTime(), v.getEndDateTime()).toMinutes();
            ImpactedAppointmentProposal proposal = computeProposalForVisit(v, duration, occupiedVisits, occupiedTable);
            proposals.add(proposal);

            // Registra subito lo slot simulato per evitare che la seconda o terza visita compromessa scelga lo stesso buco!
            occupiedVisits.add(new ClinicAppointment(
                    v.getId(), v.getAnimalId(), v.getAnimalName(),
                    proposal.getProposedVetId(), v.getVisitType(),
                    proposal.getProposedStart(), proposal.getProposedEnd(),
                    v.getClinicalNotes(), "RIPROGRAMMATO"
            ));
        }

        // 2. Riprogrammazione Chirurgie Programmate scalzate dal Tavolo Operatorio Unico
        for (SurgicalBooking s : impactedSurgeries) {
            int duration = s.getDurationMinutes();
            LocalDateTime freeStart = findNextFreeSurgicalWindow(
                    s.getVeterinarianId(), s.getStartDateTime(), duration, occupiedVisits, occupiedTable);
            LocalDateTime freeEnd = freeStart.plusMinutes(duration);

            ImpactedAppointmentProposal proposal = new ImpactedAppointmentProposal(
                    ImpactedAppointmentProposal.RecordSource.SURGICAL_TABLE,
                    s.getId(),
                    s.getAnimalId(),
                    s.getAnimalName(),
                    "Chirurgia: " + s.getProcedureName(),
                    s.getVeterinarianId(),
                    s.getStartDateTime(),
                    s.getEndDateTime(),
                    s.getVeterinarianId(),
                    freeStart,
                    freeEnd,
                    "Slittamento su primo slot libero Sala Operatoria"
            );
            proposals.add(proposal);
            occupiedTable.add(new SurgicalBooking(
                    s.getId(), s.getAnimalId(), s.getAnimalName(), s.getVeterinarianId(),
                    s.getProcedureName(), freeStart, freeEnd, false, s.getClinicalNotes(), "PRENOTATO"
            ));
        }

        return proposals;
    }

    /**
     * US-14: Sposta con un singolo click tutti gli appuntamenti compromessi della giornata
     * applicando in modo transazionale le proposte calcolate.
     */
    public List<ImpactedAppointmentProposal> applyOneClickGuidedRescheduling(LocalDate targetDate) {
        List<ImpactedAppointmentProposal> proposals = computeGuidedReschedulingProposals(targetDate);
        if (!proposals.isEmpty()) {
            tableBookingDAO.applyReschedulingProposalsInTransaction(proposals);
        }
        return proposals;
    }

    private ImpactedAppointmentProposal computeProposalForVisit(ClinicAppointment v,
                                                                int durationMinutes,
                                                                List<ClinicAppointment> occupiedVisits,
                                                                List<SurgicalBooking> occupiedTable) {
        // Strategia A: Cerca un altro Veterinario libero nello STESSO identico orario
        for (int altVet = 1; altVet <= 3; altVet++) {
            if (altVet != v.getVeterinarianId()) {
                if (isVetCompletelyFree(altVet, v.getStartDateTime(), v.getEndDateTime(), occupiedVisits, occupiedTable)) {
                    String colleagueName = Veterinarian.fromId(altVet).getFullName();
                    return new ImpactedAppointmentProposal(
                            ImpactedAppointmentProposal.RecordSource.CLINIC_VISIT,
                            v.getId(), v.getAnimalId(), v.getAnimalName(),
                            v.getVisitType().getLabel(),
                            v.getVeterinarianId(), v.getStartDateTime(), v.getEndDateTime(),
                            altVet, v.getStartDateTime(), v.getEndDateTime(),
                            "Riassegnato a collega disponibile (" + colleagueName + ")"
                    );
                }
            }
        }

        // Strategia B: Primo slot libero successivo (stesso giorno o giorno seguente)
        LocalDateTime cursor = v.getStartDateTime().plusMinutes(15);
        for (int i = 0; i < 192; i++) {
            LocalDate day = cursor.toLocalDate();
            LocalDateTime end = cursor.plusMinutes(durationMinutes);
            if (cursor.toLocalTime().isBefore(DAY_OPEN)) {
                cursor = LocalDateTime.of(day, DAY_OPEN);
                continue;
            }
            if (end.toLocalTime().isAfter(DAY_CLOSE) || !end.toLocalDate().equals(day)) {
                cursor = LocalDateTime.of(day.plusDays(1), DAY_OPEN);
                continue;
            }
            if (isVetCompletelyFree(v.getVeterinarianId(), cursor, end, occupiedVisits, occupiedTable)) {
                String label = day.equals(v.getStartDateTime().toLocalDate())
                        ? "Primo slot libero in giornata sullo stesso medico"
                        : "Primo slot libero giorno successivo (" + day + ")";
                return new ImpactedAppointmentProposal(
                        ImpactedAppointmentProposal.RecordSource.CLINIC_VISIT,
                        v.getId(), v.getAnimalId(), v.getAnimalName(),
                        v.getVisitType().getLabel(),
                        v.getVeterinarianId(), v.getStartDateTime(), v.getEndDateTime(),
                        v.getVeterinarianId(), cursor, end,
                        label
                );
            }
            cursor = cursor.plusMinutes(15);
        }
        throw new IllegalStateException("Impossibile trovare uno slot alternativo entro 72 ore.");
    }

    private LocalDateTime findNextFreeSurgicalWindow(int surgeonId,
                                                     LocalDateTime fromTime,
                                                     int durationMinutes,
                                                     List<ClinicAppointment> occupiedVisits,
                                                     List<SurgicalBooking> occupiedTable) {
        LocalDateTime cursor = fromTime.plusMinutes(15);
        for (int i = 0; i < 192; i++) {
            LocalDate day = cursor.toLocalDate();
            LocalDateTime end = cursor.plusMinutes(durationMinutes);
            if (cursor.toLocalTime().isBefore(DAY_OPEN)) {
                cursor = LocalDateTime.of(day, DAY_OPEN);
                continue;
            }
            if (end.toLocalTime().isAfter(DAY_CLOSE) || !end.toLocalDate().equals(day)) {
                cursor = LocalDateTime.of(day.plusDays(1), DAY_OPEN);
                continue;
            }
            boolean tableFree = true;
            for (SurgicalBooking b : occupiedTable) {
                if (b.overlapsWith(cursor, end)) {
                    tableFree = false;
                    break;
                }
            }
            if (tableFree && isVetCompletelyFree(surgeonId, cursor, end, occupiedVisits, occupiedTable)) {
                return cursor;
            }
            cursor = cursor.plusMinutes(15);
        }
        throw new IllegalStateException("Impossibile trovare uno slot chirurgico libero entro 72 ore.");
    }

    private boolean isVetCompletelyFree(int vetId,
                                        LocalDateTime start,
                                        LocalDateTime end,
                                        List<ClinicAppointment> occupiedVisits,
                                        List<SurgicalBooking> occupiedTable) {
        for (ClinicAppointment c : occupiedVisits) {
            if (c.getVeterinarianId() == vetId && c.overlapsWith(start, end)) {
                return false;
            }
        }
        for (SurgicalBooking s : occupiedTable) {
            if (s.getVeterinarianId() == vetId && s.overlapsWith(start, end)) {
                return false;
            }
        }
        return true;
    }
}
