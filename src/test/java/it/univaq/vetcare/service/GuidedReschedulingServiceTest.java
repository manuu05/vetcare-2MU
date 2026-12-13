package it.univaq.vetcare.service;

import it.univaq.vetcare.dao.AnimalDAO;
import it.univaq.vetcare.dao.AppointmentDAO;
import it.univaq.vetcare.dao.OperatingTableBookingDAO;
import it.univaq.vetcare.db.DatabaseManager;
import it.univaq.vetcare.model.Animal;
import it.univaq.vetcare.model.ClinicAppointment;
import it.univaq.vetcare.model.ImpactedAppointmentProposal;
import it.univaq.vetcare.model.VisitType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-14 (Sub-Task US14-1): Test automatici BDD JUnit 5 sull'identificazione di 3 visite
 * compromesse da un'urgenza fino alle 11:30, calcolo di proposte non sovrapposte e
 * applicazione dello spostamento guidato con un singolo click.
 */
public class GuidedReschedulingServiceTest {

    private File tempDbFile;
    private ClinicAgendaService agendaService;
    private OperatingTableService operatingTableService;
    private EmergencyCodeRedService emergencyService;
    private final ReschedulingSummaryFormatter formatter = new ReschedulingSummaryFormatter();

    private Animal p1;
    private Animal p2;
    private Animal p3;
    private Animal emergencyDog;

    @BeforeEach
    public void setUp() throws Exception {
        tempDbFile = File.createTempFile("vetcare_test_s3_us14_", ".db");
        DatabaseManager dbManager = new DatabaseManager("jdbc:sqlite:" + tempDbFile.getAbsolutePath());
        dbManager.initializeSchema();

        AnimalService animalService = new AnimalService(new AnimalDAO(dbManager));
        AppointmentDAO appointmentDAO = new AppointmentDAO(dbManager);
        OperatingTableBookingDAO tableBookingDAO = new OperatingTableBookingDAO(dbManager);

        agendaService = new ClinicAgendaService(appointmentDAO);
        operatingTableService = new OperatingTableService(tableBookingDAO, appointmentDAO);
        emergencyService = new EmergencyCodeRedService(tableBookingDAO, appointmentDAO);

        p1 = animalService.registerAnimal(new Animal("Kira", "Cane", "Beagle", LocalDate.of(2022, 3, 1), "F", "380260000411111", 12.0, ""));
        p2 = animalService.registerAnimal(new Animal("Simba", "Gatto", " Rosso", LocalDate.of(2021, 7, 10), "M", "380260000422222", 4.8, ""));
        p3 = animalService.registerAnimal(new Animal("Nala", "Cane", "Labrador", LocalDate.of(2020, 11, 20), "F", "380260000433333", 27.0, ""));
        emergencyDog = animalService.registerAnimal(new Animal("Rocky", "Cane", "Boxer", LocalDate.of(2019, 8, 5), "M", "380260000444444", 31.0, ""));
    }

    @AfterEach
    public void tearDown() {
        if (tempDbFile != null && tempDbFile.exists()) {
            tempDbFile.delete();
        }
    }

    @Test
    public void testEmergencyUntil1130IdentifiesThreeCompromisedVisitsAndProposesValidAlternatives() {
        // Criterio BDD US-14: Dato un intervento d'urgenza inserito fino alle 11:30
        // che entra in conflitto con 3 visite programmate, allora il sistema elenca
        // i 3 appuntamenti impattati e calcola gli slot alternativi liberi
        LocalDate day = LocalDate.of(2026, 12, 10);
        agendaService.bookAppointment(p1.getId(), 1, VisitType.VISITA_BASE, day.atTime(9, 45), "Visita 1");
        agendaService.bookAppointment(p2.getId(), 1, VisitType.VISITA_BASE, day.atTime(10, 15), "Visita 2");
        agendaService.bookAppointment(p3.getId(), 1, VisitType.VISITA_BASE, day.atTime(11, 0), "Visita 3");

        // Urgenza Codice Rosso dalle 09:40 alle 11:30 (110 minuti) sul Veterinario #1
        emergencyService.activateCodeRedEmergency(
                emergencyDog.getId(), 1, "Emorragia Interna Codice Rosso", day.atTime(9, 40), 110, "");

        List<ImpactedAppointmentProposal> proposals = emergencyService.computeGuidedReschedulingProposals(day);
        assertEquals(3, proposals.size(), "Devono essere identificati tutti e 3 gli appuntamenti compromessi");

        // Verifica assenza di sovrapposizioni reciproche tra le 3 proposte calcolate
        for (int i = 0; i < proposals.size(); i++) {
            for (int j = i + 1; j < proposals.size(); j++) {
                ImpactedAppointmentProposal a = proposals.get(i);
                ImpactedAppointmentProposal b = proposals.get(j);
                if (a.getProposedVetId() == b.getProposedVetId()) {
                    boolean overlap = a.getProposedStart().isBefore(b.getProposedEnd())
                            && b.getProposedStart().isBefore(a.getProposedEnd());
                    assertFalse(overlap, "Le proposte guidate sullo stesso medico non devono mai sovrapporsi tra loro");
                }
            }
        }
    }

    @Test
    public void testOneClickGuidedReschedulingMovesAllThreeAppointmentsAndClearsQueue() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        // Occupiamo anche Vet 2 e Vet 3 alle 10:00 così almeno una visita slitta dopo le 11:30
        agendaService.bookAppointment(p1.getId(), 1, VisitType.VISITA_BASE, day.atTime(10, 0), "");
        agendaService.bookAppointment(p2.getId(), 2, VisitType.VISITA_SPECIALISTICA, day.atTime(9, 45), "");
        agendaService.bookAppointment(p3.getId(), 3, VisitType.CONSULTO_PRE_OPERATORIO, day.atTime(9, 45), "");
        agendaService.bookAppointment(p2.getId(), 1, VisitType.PROFILASSI_VACCINO, day.atTime(10, 45), "");
        agendaService.bookAppointment(p3.getId(), 1, VisitType.VISITA_BASE, day.atTime(11, 10), "");

        emergencyService.activateCodeRedEmergency(
                emergencyDog.getId(), 1, "Chirurgia Salva-Vita", day.atTime(9, 40), 110, "");

        List<ImpactedAppointmentProposal> applied = emergencyService.applyOneClickGuidedRescheduling(day);
        assertEquals(3, applied.size());

        // Dopo il click, la coda degli appuntamenti compromessi deve risultare svuotata (0 pendenti)
        assertTrue(emergencyService.computeGuidedReschedulingProposals(day).isEmpty());

        // E tutti gli appuntamenti in agenda devono avere stato valido (PROGRAMMATO o RIPROGRAMMATO)
        for (ClinicAppointment ca : agendaService.getDailyAgenda(day)) {
            assertNotEquals("IMPATTATO_DA_URGENZA", ca.getStatus());
        }
    }

    @Test
    public void testLateEveningEmergencyRollsCompromisedSurgeryToNextMorning() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        operatingTableService.bookSurgery(p1.getId(), 2, "Chirurgia Programmata Serale", day.atTime(18, 30), 60, "");

        emergencyService.activateCodeRedEmergency(
                emergencyDog.getId(), 1, "Urgenza Serale", day.atTime(18, 15), 90, "");

        List<ImpactedAppointmentProposal> proposals = emergencyService.computeGuidedReschedulingProposals(day);
        assertEquals(1, proposals.size());
        assertEquals(day.plusDays(1).atTime(9, 0), proposals.get(0).getProposedStart(),
                "Se la giornata è conclusa oltre l'orario di chiusura, lo slot deve slittare alle 09:00 del giorno successivo");
    }

    @Test
    public void testReschedulingSummaryFormatterProducesReadableBulletin() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        agendaService.bookAppointment(p1.getId(), 1, VisitType.VISITA_BASE, day.atTime(10, 0), "");
        emergencyService.activateCodeRedEmergency(
                emergencyDog.getId(), 1, "Trauma", day.atTime(9, 40), 60, "");

        List<ImpactedAppointmentProposal> applied = emergencyService.applyOneClickGuidedRescheduling(day);
        String bulletin = formatter.formatSecretaryBulletin(applied);
        assertTrue(bulletin.contains("Kira"));
        assertTrue(bulletin.contains("1 APPUNTAMENTI SPOSTATI"));
    }
}
