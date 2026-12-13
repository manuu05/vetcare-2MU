package it.univaq.vetcare.service;

import it.univaq.vetcare.dao.*;
import it.univaq.vetcare.db.DatabaseManager;
import it.univaq.vetcare.model.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-12, US-13 & US-14 (Sub-Task US14-3): Test di integrazione End-to-End JUnit 5
 * sul caso concreto completo della traccia d'esame VetCare (arrivo cane investito
 * con allergia critica a un antibiotico, prelazione tavolo operatorio unico,
 * riprogrammazione guidata 1-click e protezione farmacologica attiva).
 */
public class EmergencyWorkflowIntegrationTest {

    private File tempDbFile;
    private AnimalService animalService;
    private AllergyAlertService allergyAlertService;
    private PrescriptionSafetyService prescriptionSafetyService;
    private MedicalRecordService medicalRecordService;
    private ClinicAgendaService clinicAgendaService;
    private OperatingTableService operatingTableService;
    private EmergencyCodeRedService emergencyCodeRedService;

    @BeforeEach
    public void setUp() throws Exception {
        tempDbFile = File.createTempFile("vetcare_test_s3_e2e_", ".db");
        DatabaseManager dbManager = new DatabaseManager("jdbc:sqlite:" + tempDbFile.getAbsolutePath());
        dbManager.initializeSchema();

        animalService = new AnimalService(new AnimalDAO(dbManager));
        allergyAlertService = new AllergyAlertService(new AllergyDAO(dbManager));
        prescriptionSafetyService = new PrescriptionSafetyService(
                allergyAlertService, new PrescriptionOverrideDAO(dbManager));
        medicalRecordService = new MedicalRecordService(
                new MedicalVisitDAO(dbManager), prescriptionSafetyService);
        AppointmentDAO appointmentDAO = new AppointmentDAO(dbManager);
        OperatingTableBookingDAO tableBookingDAO = new OperatingTableBookingDAO(dbManager);
        clinicAgendaService = new ClinicAgendaService(appointmentDAO);
        operatingTableService = new OperatingTableService(tableBookingDAO, appointmentDAO);
        emergencyCodeRedService = new EmergencyCodeRedService(tableBookingDAO, appointmentDAO);
    }

    @AfterEach
    public void tearDown() {
        if (tempDbFile != null && tempDbFile.exists()) {
            tempDbFile.delete();
        }
    }

    @Test
    public void testEndToEndExamScenarioHitDogWithAntibioticAllergyAndTablePreemption() {
        LocalDate day = LocalDate.of(2026, 12, 10);

        Animal rex = animalService.registerAnimal(new Animal(
                "Rex", "Cane", "Pastore Tedesco", LocalDate.of(2021, 4, 10),
                "M", "380260000999111", 31.5, "Paziente allergico alle Penicilline"));
        allergyAlertService.registerAllergy(rex.getId(), "PENICILLINE", "CRITICA", "Shock anafilattico");

        Animal luna = animalService.registerAnimal(new Animal(
                "Luna", "Gatto", "Europeo", LocalDate.of(2023, 2, 14),
                "F", "380260000999222", 4.0, ""));

        // 1. Agenda mattutina occupata sul Dott. Bianchi (Vet #1) e sul Tavolo Operatorio
        clinicAgendaService.bookAppointment(luna.getId(), 1, VisitType.VISITA_BASE, day.atTime(10, 0), "");

        // 2. Ore 09:40: Rex arriva investito -> attivazione Codice Rosso (fino alle 11:10)
        SurgicalBooking codeRed = emergencyCodeRedService.activateCodeRedEmergency(
                rex.getId(), 1, "Chirurgia d'urgenza per trauma da investimento",
                day.atTime(9, 40), 90, "Priorità salva-vita"
        );
        assertTrue(codeRed.isEmergencyCodeRed());

        // 3. La segretaria sposta con 1 click la visita di Luna a un collega libero (Vet #2 alle 10:00)
        List<ImpactedAppointmentProposal> moved = emergencyCodeRedService.applyOneClickGuidedRescheduling(day);
        assertEquals(1, moved.size());
        assertEquals(2, moved.get(0).getProposedVetId());

        // 4. Durante l'intervento, se il chirurgo tenta di prescrivere Amoxicillina a Rex senza Override, viene bloccato!
        MedicalVisit postOpDraft = new MedicalVisit(
                rex.getId(), LocalDateTime.of(day, day.atTime(11, 15).toLocalTime()),
                "Dott. Marco Bianchi", "Post-operatorio trauma stradale",
                "Investimento", "Sutura stabile", 31.5, 38.2,
                "Frattura ridotta chirurgicamente", "Amoxicillina iniettabile 500mg"
        );
        assertThrows(AllergySafetyBlockException.class, () ->
                medicalRecordService.recordAndConsolidateVisit(postOpDraft, false, null));
    }

    @Test
    public void testCompromisedRoutineSurgeryIsRescheduledAfterEmergencyWithoutTableOverlap() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        Animal a1 = animalService.registerAnimal(new Animal("Milo", "Cane", "Setter", LocalDate.of(2020, 5, 1), "M", "380260000999333", 22.0, ""));
        Animal a2 = animalService.registerAnimal(new Animal("Zoe", "Cane", "Husky", LocalDate.of(2021, 9, 9), "F", "380260000999444", 24.0, ""));

        operatingTableService.bookSurgery(a1.getId(), 2, "Ovariectomia Programmata", day.atTime(10, 0), 60, "");
        emergencyCodeRedService.activateCodeRedEmergency(a2.getId(), 1, "Emorragia Acuta", day.atTime(9, 45), 90, "");

        List<ImpactedAppointmentProposal> applied = emergencyCodeRedService.applyOneClickGuidedRescheduling(day);
        assertEquals(1, applied.size());
        assertFalse(applied.get(0).getProposedStart().isBefore(day.atTime(11, 15)),
                "La chirurgia riprogrammata deve iniziare solo dopo il termine dell'urgenza delle 11:15");
    }

    @Test
    public void testOperatingTableRejectsNewRoutineBookingDuringActiveCodeRedEmergency() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        Animal a1 = animalService.registerAnimal(new Animal("Leo", "Gatto", "Persiano", LocalDate.of(2022, 8, 8), "M", "380260000999555", 5.1, ""));

        emergencyCodeRedService.activateCodeRedEmergency(a1.getId(), 3, "Trauma Addominale", day.atTime(10, 0), 90, "");

        OperatingTableConflictException ex = assertThrows(OperatingTableConflictException.class, () ->
                operatingTableService.bookSurgery(a1.getId(), 1, "Detartrasi", day.atTime(10, 30), 45, ""));
        assertTrue(ex.getMessage().contains("URGENZA CODICE ROSSO IN CORSO"));
    }
}
