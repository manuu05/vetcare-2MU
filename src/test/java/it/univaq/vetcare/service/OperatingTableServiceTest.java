package it.univaq.vetcare.service;

import it.univaq.vetcare.dao.AnimalDAO;
import it.univaq.vetcare.dao.AppointmentDAO;
import it.univaq.vetcare.dao.OperatingTableBookingDAO;
import it.univaq.vetcare.db.DatabaseManager;
import it.univaq.vetcare.model.Animal;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.VisitType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-12 (Sub-Task US12-2): Test automatici BDD JUnit 5 sulla prenotazione esclusiva
 * dell'Unico Tavolo Operatorio e sul blocco di prenotazioni concorrenti con ricalcolo nel catch.
 */
public class OperatingTableServiceTest {

    private File tempDbFile;
    private ClinicAgendaService agendaService;
    private OperatingTableService operatingTableService;
    private Animal rex;
    private Animal luna;

    @BeforeEach
    public void setUp() throws Exception {
        tempDbFile = File.createTempFile("vetcare_test_s3_us12_", ".db");
        DatabaseManager dbManager = new DatabaseManager("jdbc:sqlite:" + tempDbFile.getAbsolutePath());
        dbManager.initializeSchema();

        AnimalService animalService = new AnimalService(new AnimalDAO(dbManager));
        AppointmentDAO appointmentDAO = new AppointmentDAO(dbManager);
        OperatingTableBookingDAO tableBookingDAO = new OperatingTableBookingDAO(dbManager);

        agendaService = new ClinicAgendaService(appointmentDAO);
        operatingTableService = new OperatingTableService(tableBookingDAO, appointmentDAO);

        rex = animalService.registerAnimal(new Animal(
                "Rex", "Cane", "Pastore Tedesco", LocalDate.of(2021, 5, 14),
                "M", "380260000101010", 32.0, ""));
        luna = animalService.registerAnimal(new Animal(
                "Luna", "Gatto", "Europeo", LocalDate.of(2023, 3, 10),
                "F", "380260000202020", 4.2, ""));
    }

    @AfterEach
    public void tearDown() {
        if (tempDbFile != null && tempDbFile.exists()) {
            tempDbFile.delete();
        }
    }

    @Test
    public void testSingleOperatingTableBlocksConcurrentSurgeryFromAnotherVeterinarian() {
        // Criterio BDD US-12: Dato il tavolo operatorio libero dalle 10:30 alle 12:00,
        // quando Vet #1 prenota un intervento in tale orario, qualsiasi tentativo contestuale
        // di altri veterinari viene respinto con spiegazione del conflitto
        LocalDate day = LocalDate.of(2026, 12, 10);
        SurgicalBooking first = operatingTableService.bookSurgery(
                rex.getId(), 1, "Osteosintesi Femore", day.atTime(10, 30), 90, "");
        assertEquals(day.atTime(12, 0), first.getEndDateTime());

        LocalDateTime suggestedInCatch = null;
        try {
            operatingTableService.bookSurgery(
                    luna.getId(), 2, "Sterilizzazione", day.atTime(11, 0), 60, "");
            fail("Attesa OperatingTableConflictException per contesa dell'unico tavolo operatorio");
        } catch (OperatingTableConflictException ex) {
            assertTrue(ex.isTableExclusivityConflict());
            assertTrue(ex.getMessage().contains("CONFLITTO UNICO TAVOLO OPERATORIO"));
            suggestedInCatch = operatingTableService.suggestNextAvailableTableSlot(2, day.atTime(11, 0), 60);
        }

        assertEquals(day.atTime(12, 0), suggestedInCatch,
                "Nel blocco catch deve essere proposto il primo slot libero alle 12:00");
    }

    @Test
    public void testSurgeonCannotBookTableWhileBusyWithOrdinaryClinicVisit() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        agendaService.bookAppointment(rex.getId(), 1, VisitType.VISITA_SPECIALISTICA, day.atTime(9, 0), "");

        LocalDateTime nextFree = null;
        try {
            operatingTableService.bookSurgery(luna.getId(), 1, "Chirurgia Tessuti Molli", day.atTime(9, 15), 60, "");
            fail("Il chirurgo impegnato in visita non può prenotare la sala operatoria nello stesso orario");
        } catch (OperatingTableConflictException ex) {
            assertFalse(ex.isTableExclusivityConflict());
            assertTrue(ex.getMessage().contains("CONFLITTO AGENDA CHIRURGO"));
            nextFree = operatingTableService.suggestNextAvailableTableSlot(1, day.atTime(9, 15), 60);
        }

        assertEquals(day.atTime(9, 45), nextFree);
    }

    @Test
    public void testOtherVeterinarianCanPerformOrdinaryVisitWhileOperatingTableIsOccupied() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        operatingTableService.bookSurgery(rex.getId(), 1, "Chirurgia Addominale", day.atTime(10, 30), 90, "");

        assertDoesNotThrow(() ->
                agendaService.bookAppointment(luna.getId(), 2, VisitType.PROFILASSI_VACCINO, day.atTime(11, 0), ""));
    }

    @Test
    public void testBackToBackSurgeriesOnSingleOperatingTableAreAllowed() {
        LocalDate day = LocalDate.of(2026, 12, 10);
        operatingTableService.bookSurgery(rex.getId(), 1, "Intervento 1", day.atTime(10, 30), 90, "");

        SurgicalBooking second = assertDoesNotThrow(() ->
                operatingTableService.bookSurgery(luna.getId(), 2, "Intervento 2", day.atTime(12, 0), 60, ""));
        assertEquals(day.atTime(13, 0), second.getEndDateTime());
    }
}
