package it.univaq.vetcare.service;

import it.univaq.vetcare.dao.AnimalDAO;
import it.univaq.vetcare.dao.AppointmentDAO;
import it.univaq.vetcare.dao.OperatingTableBookingDAO;
import it.univaq.vetcare.db.DatabaseManager;
import it.univaq.vetcare.model.Animal;
import it.univaq.vetcare.model.ImpactedAppointmentProposal;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.VisitType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-13 (Sub-Task US13-2): Test automatici BDD JUnit 5 sull'attivazione di un'Urgenza
 * Codice Rosso (es. animale investito alle 09:40) con prelazione immediata sul
 * Tavolo Operatorio Unico e sul Veterinario di turno.
 */
public class EmergencyCodeRedServiceTest {

    private File tempDbFile;
    private ClinicAgendaService agendaService;
    private OperatingTableService operatingTableService;
    private EmergencyCodeRedService emergencyService;
    private Animal traumaDog;
    private Animal routineCat;

    @BeforeEach
    public void setUp() throws Exception {
        tempDbFile = File.createTempFile("vetcare_test_s3_us13_", ".db");
        DatabaseManager dbManager = new DatabaseManager("jdbc:sqlite:" + tempDbFile.getAbsolutePath());
        dbManager.initializeSchema();

        AnimalService animalService = new AnimalService(new AnimalDAO(dbManager));
        AppointmentDAO appointmentDAO = new AppointmentDAO(dbManager);
        OperatingTableBookingDAO tableBookingDAO = new OperatingTableBookingDAO(dbManager);

        agendaService = new ClinicAgendaService(appointmentDAO);
        operatingTableService = new OperatingTableService(tableBookingDAO, appointmentDAO);
        emergencyService = new EmergencyCodeRedService(tableBookingDAO, appointmentDAO);

        traumaDog = animalService.registerAnimal(new Animal(
                "Bruno", "Cane", "Meticcio", LocalDate.of(2022, 1, 15),
                "M", "380260000909090", 24.5, "Arrivo in emergenza per investimento"));
        routineCat = animalService.registerAnimal(new Animal(
                "Micia", "Gatto", "Siamese", LocalDate.of(2023, 6, 1),
                "F", "380260000808080", 3.9, ""));
    }

    @AfterEach
    public void tearDown() {
        if (tempDbFile != null && tempDbFile.exists()) {
            tempDbFile.delete();
        }
    }

    @Test
    public void testCodeRedEmergencyAt0940PreemptsOperatingTableImmediately() {
        // Criterio BDD US-13: Dato il sopraggiungere di un'urgenza critica alle 09:40,
        // quando l'operatore seleziona 'Attiva Urgenza Codice Rosso' assegnando il Veterinario di turno,
        // allora il sistema alloca il tavolo operatorio con priorità assoluta
        LocalDate day = LocalDate.of(2026, 12, 10);
        operatingTableService.bookSurgery(routineCat.getId(), 2, "Sterilizzazione Programmata", day.atTime(9, 30), 60, "");

        SurgicalBooking emergency = emergencyService.activateCodeRedEmergency(
                traumaDog.getId(), 1, "Chirurgia Emorragia Interna da Investimento",
                day.atTime(9, 40), 90, "Codice Rosso immediato"
        );

        assertNotNull(emergency.getId());
        assertTrue(emergency.isEmergencyCodeRed());
        assertEquals("URGENZA_CODICE_ROSSO", emergency.getStatus());

        // Il tavolo operatorio risulta ora occupato dall'urgenza e la chirurgia programmata è marcata come impattata
        List<ImpactedAppointmentProposal> impacted = emergencyService.computeGuidedReschedulingProposals(day);
        assertEquals(1, impacted.size());
        assertEquals(ImpactedAppointmentProposal.RecordSource.SURGICAL_TABLE, impacted.get(0).getSource());
    }

    @Test
    public void testCodeRedEmergencyPreemptsDutyVeterinarianVisitsLeavingColleaguesUntouched() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        agendaService.bookAppointment(routineCat.getId(), 1, VisitType.VISITA_BASE, day.atTime(10, 0), "Visita Vet 1");
        agendaService.bookAppointment(routineCat.getId(), 3, VisitType.PROFILASSI_VACCINO, day.atTime(10, 0), "Vaccino Vet 3");

        emergencyService.activateCodeRedEmergency(
                traumaDog.getId(), 1, "Stabilizzazione Trauma Toracico",
                day.atTime(9, 40), 90, ""
        );

        List<ImpactedAppointmentProposal> impacted = emergencyService.computeGuidedReschedulingProposals(day);
        assertEquals(1, impacted.size(), "Solo la visita del medico assegnato all'urgenza deve risultare compromessa");
        assertEquals(1, impacted.get(0).getOriginalVetId());
    }

    @Test
    public void testCodeRedEmergencyRejectsInvalidDurationOrMissingProcedure() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        assertThrows(ValidationException.class, () ->
                emergencyService.activateCodeRedEmergency(traumaDog.getId(), 1, "", day.atTime(9, 40), 60, ""));
        assertThrows(ValidationException.class, () ->
                emergencyService.activateCodeRedEmergency(traumaDog.getId(), 1, "Trauma", day.atTime(9, 40), 5, ""));
    }

    @Test
    public void testCodeRedEmergencyOnFreeScheduleProducesZeroImpactedAppointments() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        SurgicalBooking emergency = emergencyService.activateCodeRedEmergency(
                traumaDog.getId(), 2, "Torsione Gastrica Acuta", day.atTime(14, 0), 90, "");

        assertTrue(emergency.isEmergencyCodeRed());
        assertTrue(emergencyService.computeGuidedReschedulingProposals(day).isEmpty());
    }
}
