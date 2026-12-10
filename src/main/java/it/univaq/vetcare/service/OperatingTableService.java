package it.univaq.vetcare.service;

import it.univaq.vetcare.dao.AppointmentDAO;
import it.univaq.vetcare.dao.OperatingTableBookingDAO;
import it.univaq.vetcare.model.ClinicAppointment;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.Veterinarian;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * US-12: Servizio per la prenotazione esclusiva dell'Unico Tavolo Operatorio condiviso
 * tra i 3 veterinari dell'ambulatorio.
 * Applica rigorosamente il pattern RF-01: un metodo centralizzato rileva i conflitti,
 * bookSurgery() solleva solo OperatingTableConflictException, mentre
 * suggestNextAvailableTableSlot() viene invocato nel blocco catch del chiamante.
 */
public class OperatingTableService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final LocalTime CLINIC_OPEN = LocalTime.of(8, 0);
    private static final LocalTime CLINIC_CLOSE = LocalTime.of(20, 0);

    private final OperatingTableBookingDAO tableBookingDAO;
    private final AppointmentDAO appointmentDAO;

    public OperatingTableService(OperatingTableBookingDAO tableBookingDAO, AppointmentDAO appointmentDAO) {
        this.tableBookingDAO = tableBookingDAO;
        this.appointmentDAO = appointmentDAO;
    }

    public synchronized SurgicalBooking bookSurgery(int animalId,
                                                    int veterinarianId,
                                                    String procedureName,
                                                    LocalDateTime startDateTime,
                                                    int durationMinutes,
                                                    String clinicalNotes) {
        if (animalId <= 0) {
            throw new ValidationException("Selezionare un paziente valido per l'intervento chirurgico.");
        }
        Veterinarian surgeon = Veterinarian.fromId(veterinarianId);
        if (procedureName == null || procedureName.trim().isEmpty()) {
            throw new ValidationException("Indicare il tipo di intervento chirurgico.");
        }
        if (startDateTime == null) {
            throw new ValidationException("Indicare data e ora di inizio dell'intervento.");
        }
        if (durationMinutes < 20 || durationMinutes > 360) {
            throw new ValidationException("La durata dell'intervento chirurgico deve essere compresa tra 20 e 360 minuti.");
        }

        LocalDateTime endDateTime = startDateTime.plusMinutes(durationMinutes);
        if (startDateTime.toLocalTime().isBefore(CLINIC_OPEN) || endDateTime.toLocalTime().isAfter(CLINIC_CLOSE)) {
            throw new ValidationException("Gli interventi programmati devono svolgersi tra le 08:00 e le 20:00.");
        }

        Optional<SurgicalBooking> tableConflict = findConflictingTableBooking(startDateTime.toLocalDate(), startDateTime, endDateTime);
        if (tableConflict.isPresent()) {
            SurgicalBooking existing = tableConflict.get();
            Veterinarian holder = Veterinarian.fromId(existing.getVeterinarianId());
            String prefix = existing.isEmergencyCodeRed()
                    ? "BLOCCO SALA OPERATORIA (URGENZA CODICE ROSSO IN CORSO): "
                    : "CONFLITTO UNICO TAVOLO OPERATORIO: ";
            throw new OperatingTableConflictException(
                    prefix + "la sala chirurgica è già occupata dalle "
                            + existing.getStartDateTime().format(TIME_FMT) + " alle "
                            + existing.getEndDateTime().format(TIME_FMT) + " da "
                            + holder.getFullName() + " per '" + existing.getProcedureName() + "'"
                            + (existing.getAnimalName() != null ? " (Paziente: " + existing.getAnimalName() + ")" : "") + ".",
                    true
            );
        }

        Optional<ClinicAppointment> vetVisitConflict = findConflictingSurgeonVisit(
                startDateTime.toLocalDate(), veterinarianId, startDateTime, endDateTime);
        if (vetVisitConflict.isPresent()) {
            ClinicAppointment visit = vetVisitConflict.get();
            throw new OperatingTableConflictException(
                    "CONFLITTO AGENDA CHIRURGO: " + surgeon.getFullName()
                            + " ha già una visita ambulatoriale dalle "
                            + visit.getStartDateTime().format(TIME_FMT) + " alle "
                            + visit.getEndDateTime().format(TIME_FMT) + " (" + visit.getVisitType().getLabel() + ").",
                    false
            );
        }

        SurgicalBooking toSave = new SurgicalBooking(
                animalId, veterinarianId, procedureName.trim(),
                startDateTime, durationMinutes, false, clinicalNotes
        );
        return tableBookingDAO.insert(toSave);
    }

    public Optional<SurgicalBooking> findConflictingTableBooking(LocalDate day,
                                                                 LocalDateTime start,
                                                                 LocalDateTime end) {
        for (SurgicalBooking b : tableBookingDAO.findByDay(day)) {
            if (b.isOccupyingTable() && b.overlapsWith(start, end)) {
                return Optional.of(b);
            }
        }
        return Optional.empty();
    }

    public Optional<ClinicAppointment> findConflictingSurgeonVisit(LocalDate day,
                                                                   int veterinarianId,
                                                                   LocalDateTime start,
                                                                   LocalDateTime end) {
        for (ClinicAppointment visit : appointmentDAO.findByDay(day)) {
            boolean active = !"IMPATTATO_DA_URGENZA".equalsIgnoreCase(visit.getStatus())
                    && !"ANNULLATO".equalsIgnoreCase(visit.getStatus());
            if (active && visit.getVeterinarianId() == veterinarianId && visit.overlapsWith(start, end)) {
                return Optional.of(visit);
            }
        }
        return Optional.empty();
    }

    /**
     * Metodo da invocare esplicitamente nel blocco catch(OperatingTableConflictException)
     * per calcolare la prima fascia oraria in cui sia il Tavolo Operatorio Unico
     * sia il chirurgo selezionato sono contemporaneamente liberi.
     */
    public LocalDateTime suggestNextAvailableTableSlot(int veterinarianId,
                                                       LocalDateTime requestedStart,
                                                       int durationMinutes) {
        LocalDateTime cursor = requestedStart.plusMinutes(15);
        for (int guard = 0; guard < 96; guard++) {
            LocalDate day = cursor.toLocalDate();
            LocalDateTime end = cursor.plusMinutes(durationMinutes);
            if (cursor.toLocalTime().isBefore(CLINIC_OPEN)) {
                cursor = LocalDateTime.of(day, LocalTime.of(9, 0));
                continue;
            }
            if (end.toLocalTime().isAfter(CLINIC_CLOSE) || !end.toLocalDate().equals(day)) {
                cursor = LocalDateTime.of(day.plusDays(1), LocalTime.of(9, 0));
                continue;
            }

            Optional<SurgicalBooking> tc = findConflictingTableBooking(day, cursor, end);
            if (tc.isPresent()) {
                cursor = tc.get().getEndDateTime();
                continue;
            }
            Optional<ClinicAppointment> vc = findConflictingSurgeonVisit(day, veterinarianId, cursor, end);
            if (vc.isPresent()) {
                cursor = vc.get().getEndDateTime();
                continue;
            }
            return cursor;
        }
        throw new IllegalStateException("Nessuno slot chirurgico disponibile nelle prossime 48 ore.");
    }

    public List<SurgicalBooking> getDailyTableSchedule(LocalDate day) {
        return tableBookingDAO.findByDay(day);
    }

    public List<SurgicalBooking> getWeeklyTableSchedule(LocalDate weekStart) {
        return tableBookingDAO.findByDateRange(weekStart, weekStart.plusDays(6));
    }
}
