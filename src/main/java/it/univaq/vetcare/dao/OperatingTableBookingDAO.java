package it.univaq.vetcare.dao;

import it.univaq.vetcare.db.DatabaseManager;
import it.univaq.vetcare.model.ClinicAppointment;
import it.univaq.vetcare.model.ImpactedAppointmentProposal;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.VisitType;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * US-12, US-13 & US-14: DAO per la gestione transazionale dell'Unico Tavolo Operatorio,
 * della prelazione immediata delle Urgenze Codice Rosso e dell'aggiornamento atomico
 * a 1-click degli appuntamenti compromessi.
 */
public class OperatingTableBookingDAO {

    private final DatabaseManager dbManager;

    public OperatingTableBookingDAO(DatabaseManager dbManager) {
        this.dbManager = dbManager;
    }

    public SurgicalBooking insert(SurgicalBooking booking) {
        String sql = "INSERT INTO operating_table_bookings "
                + "(animal_id, veterinarian_id, procedure_name, start_datetime, end_datetime, "
                + "emergency_code_red, clinical_notes, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, booking.getAnimalId());
            ps.setInt(2, booking.getVeterinarianId());
            ps.setString(3, booking.getProcedureName());
            ps.setString(4, booking.getStartDateTime().toString());
            ps.setString(5, booking.getEndDateTime().toString());
            ps.setInt(6, booking.isEmergencyCodeRed() ? 1 : 0);
            ps.setString(7, booking.getClinicalNotes());
            ps.setString(8, booking.getStatus());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    booking.setId(rs.getInt(1));
                }
            }
            return booking;
        } catch (SQLException e) {
            throw new RuntimeException("Errore salvataggio prenotazione tavolo operatorio: " + e.getMessage(), e);
        }
    }

    public List<SurgicalBooking> findByDateRange(LocalDate fromDate, LocalDate toDate) {
        String sql = "SELECT otb.*, a.name AS animal_name "
                + "FROM operating_table_bookings otb "
                + "INNER JOIN animals a ON a.id = otb.animal_id "
                + "WHERE otb.start_datetime >= ? AND otb.start_datetime < ? "
                + "  AND otb.status <> 'ANNULLATO' "
                + "ORDER BY otb.start_datetime ASC";
        List<SurgicalBooking> result = new ArrayList<>();
        String fromStr = fromDate.atStartOfDay().toString();
        String toStr = toDate.plusDays(1).atStartOfDay().toString();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, fromStr);
            ps.setString(2, toStr);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapSurgicalRow(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new RuntimeException("Errore lettura calendario sala operatoria: " + e.getMessage(), e);
        }
    }

    public List<SurgicalBooking> findByDay(LocalDate day) {
        return findByDateRange(day, day);
    }

    /**
     * US-13: Attiva in un'unica transazione atomica un'Urgenza Codice Rosso con prelazione
     * assoluta sul Tavolo Operatorio Unico e sul Veterinario di turno, marcando come
     * IMPATTATO_DA_URGENZA gli slot programmati che vengono travolti dall'emergenza.
     */
    public SurgicalBooking insertEmergencyAndPreemptConflicts(SurgicalBooking emergencyBooking,
                                                              List<Integer> impactedSurgeryIds,
                                                              List<Integer> impactedClinicVisitIds) {
        try {
            dbManager.executeInTransaction(conn -> {
                if (!impactedSurgeryIds.isEmpty()) {
                    String updSurg = "UPDATE operating_table_bookings SET status = 'IMPATTATO_DA_URGENZA' WHERE id = ?";
                    try (PreparedStatement ps = conn.prepareStatement(updSurg)) {
                        for (Integer id : impactedSurgeryIds) {
                            ps.setInt(1, id);
                            ps.executeUpdate();
                        }
                    }
                }
                if (!impactedClinicVisitIds.isEmpty()) {
                    String updVis = "UPDATE clinic_appointments SET status = 'IMPATTATO_DA_URGENZA' WHERE id = ?";
                    try (PreparedStatement ps = conn.prepareStatement(updVis)) {
                        for (Integer id : impactedClinicVisitIds) {
                            ps.setInt(1, id);
                            ps.executeUpdate();
                        }
                    }
                }
                String ins = "INSERT INTO operating_table_bookings "
                        + "(animal_id, veterinarian_id, procedure_name, start_datetime, end_datetime, "
                        + "emergency_code_red, clinical_notes, status) VALUES (?, ?, ?, ?, ?, 1, ?, 'URGENZA_CODICE_ROSSO')";
                try (PreparedStatement ps = conn.prepareStatement(ins, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, emergencyBooking.getAnimalId());
                    ps.setInt(2, emergencyBooking.getVeterinarianId());
                    ps.setString(3, emergencyBooking.getProcedureName());
                    ps.setString(4, emergencyBooking.getStartDateTime().toString());
                    ps.setString(5, emergencyBooking.getEndDateTime().toString());
                    ps.setString(6, emergencyBooking.getClinicalNotes());
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            emergencyBooking.setId(rs.getInt(1));
                        }
                    }
                }
            });
            return emergencyBooking;
        } catch (Exception e) {
            throw new RuntimeException("Errore transazionale attivazione Urgenza Codice Rosso: " + e.getMessage(), e);
        }
    }

    public List<ClinicAppointment> findImpactedClinicVisits(LocalDate day) {
        String sql = "SELECT ca.*, a.name AS animal_name "
                + "FROM clinic_appointments ca "
                + "INNER JOIN animals a ON a.id = ca.animal_id "
                + "WHERE ca.start_datetime >= ? AND ca.start_datetime < ? "
                + "  AND ca.status = 'IMPATTATO_DA_URGENZA' "
                + "ORDER BY ca.start_datetime ASC";
        List<ClinicAppointment> list = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, day.atStartOfDay().toString());
            ps.setString(2, day.plusDays(1).atStartOfDay().toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new ClinicAppointment(
                            rs.getInt("id"),
                            rs.getInt("animal_id"),
                            rs.getString("animal_name"),
                            rs.getInt("veterinarian_id"),
                            VisitType.fromNameOrDefault(rs.getString("visit_type")),
                            LocalDateTime.parse(rs.getString("start_datetime")),
                            LocalDateTime.parse(rs.getString("end_datetime")),
                            rs.getString("clinical_notes"),
                            rs.getString("status")
                    ));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new RuntimeException("Errore lettura visite impattate: " + e.getMessage(), e);
        }
    }

    public List<SurgicalBooking> findImpactedSurgeries(LocalDate day) {
        String sql = "SELECT otb.*, a.name AS animal_name "
                + "FROM operating_table_bookings otb "
                + "INNER JOIN animals a ON a.id = otb.animal_id "
                + "WHERE otb.start_datetime >= ? AND otb.start_datetime < ? "
                + "  AND otb.status = 'IMPATTATO_DA_URGENZA' "
                + "ORDER BY otb.start_datetime ASC";
        List<SurgicalBooking> list = new ArrayList<>();
        try (Connection conn = dbManager.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, day.atStartOfDay().toString());
            ps.setString(2, day.plusDays(1).atStartOfDay().toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSurgicalRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new RuntimeException("Errore lettura chirurgie impattate: " + e.getMessage(), e);
        }
    }

    /**
     * US-14: Applica con 1 click tutte le proposte di riprogrammazione guidata in un'unica transazione.
     */
    public void applyReschedulingProposalsInTransaction(List<ImpactedAppointmentProposal> proposals) {
        try {
            dbManager.executeInTransaction(conn -> {
                String updVisit = "UPDATE clinic_appointments "
                        + "SET veterinarian_id = ?, start_datetime = ?, end_datetime = ?, status = 'RIPROGRAMMATO' "
                        + "WHERE id = ?";
                String updSurg = "UPDATE operating_table_bookings "
                        + "SET veterinarian_id = ?, start_datetime = ?, end_datetime = ?, status = 'PRENOTATO' "
                        + "WHERE id = ?";
                try (PreparedStatement psVis = conn.prepareStatement(updVisit);
                     PreparedStatement psSurg = conn.prepareStatement(updSurg)) {
                    for (ImpactedAppointmentProposal p : proposals) {
                        if (p.getSource() == ImpactedAppointmentProposal.RecordSource.CLINIC_VISIT) {
                            psVis.setInt(1, p.getProposedVetId());
                            psVis.setString(2, p.getProposedStart().toString());
                            psVis.setString(3, p.getProposedEnd().toString());
                            psVis.setInt(4, p.getRecordId());
                            psVis.executeUpdate();
                        } else {
                            psSurg.setInt(1, p.getProposedVetId());
                            psSurg.setString(2, p.getProposedStart().toString());
                            psSurg.setString(3, p.getProposedEnd().toString());
                            psSurg.setInt(4, p.getRecordId());
                            psSurg.executeUpdate();
                        }
                    }
                }
            });
        } catch (Exception e) {
            throw new RuntimeException("Errore applicazione riprogrammazione guidata 1-click: " + e.getMessage(), e);
        }
    }

    private SurgicalBooking mapSurgicalRow(ResultSet rs) throws SQLException {
        return new SurgicalBooking(
                rs.getInt("id"),
                rs.getInt("animal_id"),
                rs.getString("animal_name"),
                rs.getInt("veterinarian_id"),
                rs.getString("procedure_name"),
                LocalDateTime.parse(rs.getString("start_datetime")),
                LocalDateTime.parse(rs.getString("end_datetime")),
                rs.getInt("emergency_code_red") == 1,
                rs.getString("clinical_notes"),
                rs.getString("status")
        );
    }
}
