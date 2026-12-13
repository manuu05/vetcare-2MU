package it.univaq.vetcare.ui;

import it.univaq.vetcare.model.Animal;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.Veterinarian;
import it.univaq.vetcare.service.AnimalService;
import it.univaq.vetcare.service.OperatingTableConflictException;
import it.univaq.vetcare.service.OperatingTableService;
import it.univaq.vetcare.service.ValidationException;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * US-12 (Sub-Task US12-3): Maschera GUI per la prenotazione esclusiva dell'Unico
 * Tavolo Operatorio condiviso tra i 3 veterinari.
 * In caso di collisione, il blocco catch invoca suggestNextAvailableTableSlot()
 * proponendo automaticamente la prima finestra libera.
 */
public class OperatingTablePanel extends JPanel {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final OperatingTableService operatingTableService;
    private final AnimalService animalService;

    private final JComboBox<Animal> cmbPatient;
    private final JComboBox<Veterinarian> cmbSurgeon;
    private final JComboBox<String> cmbProcedure;
    private final JComboBox<Integer> cmbDuration;
    private final JTextField txtDate;
    private final JTextField txtStartTime;
    private final JTextField txtNotes;

    private final DefaultTableModel tableModel;
    private final JTextArea weeklyArea;
    private Runnable onScheduleChangedCallback;

    public OperatingTablePanel(OperatingTableService operatingTableService, AnimalService animalService) {
        this.operatingTableService = operatingTableService;
        this.animalService = animalService;

        setLayout(new BorderLayout(10, 10));
        setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel formBox = new JPanel(new BorderLayout(8, 8));
        formBox.setBorder(new TitledBorder(
                "US-12: Prenotazione Unico Tavolo Operatorio (Risorsa Esclusiva Condivisa tra i 3 Chirurghi)"));

        JPanel grid = new JPanel(new GridLayout(0, 4, 8, 6));
        cmbPatient = new JComboBox<>();
        cmbSurgeon = new JComboBox<>(Veterinarian.values());
        cmbProcedure = new JComboBox<>(new String[]{
                "Osteosintesi Frattura / Ortopedia",
                "Sterilizzazione / Ovariectomia",
                "Chirurgia Addominale / Rimozione Corpo Estraneo",
                "Detartrasi Chirurgica in Anestesia"
        });
        cmbProcedure.setEditable(true);
        cmbDuration = new JComboBox<>(new Integer[]{45, 60, 90, 120});
        cmbDuration.setSelectedItem(90);
        txtDate = new JTextField(LocalDate.now().toString());
        txtStartTime = new JTextField("10:30");
        txtNotes = new JTextField("Monitoraggio multiparametrico in anestesia gassosa");

        grid.add(new JLabel("Paziente *:"));
        grid.add(cmbPatient);
        grid.add(new JLabel("Chirurgo Responsabile *:"));
        grid.add(cmbSurgeon);
        grid.add(new JLabel("Intervento Chirurgico *:"));
        grid.add(cmbProcedure);
        grid.add(new JLabel("Durata Sala (minuti) *:"));
        grid.add(cmbDuration);
        grid.add(new JLabel("Data (YYYY-MM-DD) *:"));
        grid.add(txtDate);
        grid.add(new JLabel("Ora Inizio (HH:MM) *:"));
        grid.add(txtStartTime);
        grid.add(new JLabel("Note Anestesia / Sala:"));
        grid.add(txtNotes);

        JButton btnBookTable = new JButton("Prenota Tavolo Operatorio Unico");
        btnBookTable.setBackground(new Color(15, 118, 110));
        btnBookTable.setForeground(Color.WHITE);
        btnBookTable.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnBookTable.setOpaque(true);
        btnBookTable.addActionListener(e -> handleTableBooking());

        JButton btnRefresh = new JButton("Aggiorna Calendario Sala");
        btnRefresh.addActionListener(e -> refreshViews());

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
        btnRow.add(btnRefresh);
        btnRow.add(btnBookTable);

        formBox.add(grid, BorderLayout.CENTER);
        formBox.add(btnRow, BorderLayout.SOUTH);

        JPanel dailyBox = new JPanel(new BorderLayout(6, 6));
        dailyBox.setBorder(new TitledBorder("Occupazione Giornaliera della Sala Chirurgica (Tavolo Operatorio Unico)"));
        tableModel = new DefaultTableModel(
                new Object[]{"ID", "Fascia Oraria", "Stato / Priorità", "Paziente", "Chirurgo", "Intervento", "Note"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable surgeryTable = new JTable(tableModel);
        surgeryTable.setRowHeight(26);
        dailyBox.add(new JScrollPane(surgeryTable), BorderLayout.CENTER);

        weeklyArea = new JTextArea(6, 80);
        weeklyArea.setEditable(false);
        weeklyArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JPanel weeklyBox = new JPanel(new BorderLayout());
        weeklyBox.setBorder(new TitledBorder("Programmazione Chirurgica Settimanale (7 Giorni)"));
        weeklyBox.add(new JScrollPane(weeklyArea), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, dailyBox, weeklyBox);
        split.setResizeWeight(0.62);

        add(formBox, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    private void handleTableBooking() {
        Animal animal = (Animal) cmbPatient.getSelectedItem();
        Veterinarian surgeon = (Veterinarian) cmbSurgeon.getSelectedItem();
        Object procObj = cmbProcedure.getSelectedItem();
        Integer duration = (Integer) cmbDuration.getSelectedItem();
        if (animal == null || surgeon == null || procObj == null || duration == null) {
            return;
        }

        LocalDateTime requestedStart = null;
        try {
            LocalDate date = LocalDate.parse(txtDate.getText().trim());
            LocalTime time = LocalTime.parse(txtStartTime.getText().trim());
            requestedStart = LocalDateTime.of(date, time);

            SurgicalBooking saved = operatingTableService.bookSurgery(
                    animal.getId(),
                    surgeon.getId(),
                    procObj.toString().trim(),
                    requestedStart,
                    duration,
                    txtNotes.getText().trim()
            );
            refreshViews();
            if (onScheduleChangedCallback != null) {
                onScheduleChangedCallback.run();
            }
            JOptionPane.showMessageDialog(this,
                    "Tavolo Operatorio prenotato per " + animal.getName() + "!\n"
                            + "Chirurgo: " + surgeon.getFullName()
                            + "\nFascia bloccata: " + saved.getStartDateTime().format(TIME_FMT)
                            + " - " + saved.getEndDateTime().format(TIME_FMT),
                    "Prenotazione Chirurgica Confermata (US-12)", JOptionPane.INFORMATION_MESSAGE);
        } catch (OperatingTableConflictException conflictEx) {
            String suggestion = "";
            if (requestedStart != null) {
                LocalDateTime nextFree = operatingTableService.suggestNextAvailableTableSlot(
                        surgeon.getId(), requestedStart, duration);
                txtDate.setText(nextFree.toLocalDate().toString());
                txtStartTime.setText(nextFree.toLocalTime().format(TIME_FMT));
                suggestion = "\n\nPrima fascia libera per Tavolo + "
                        + surgeon.getFullName() + ": " + nextFree.toLocalDate() + " ore "
                        + nextFree.toLocalTime().format(TIME_FMT) + " (già pre-impostata nei campi).";
            }
            JOptionPane.showMessageDialog(this, conflictEx.getMessage() + suggestion,
                    "Blocco Concorrenza Tavolo Operatorio Unico (US-12)", JOptionPane.ERROR_MESSAGE);
        } catch (ValidationException vex) {
            JOptionPane.showMessageDialog(this, vex.getMessage(),
                    "Errore Validazione Prenotazione", JOptionPane.WARNING_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Formato data/ora non valido (usare YYYY-MM-DD e HH:MM).",
                    "Errore Formato", JOptionPane.ERROR_MESSAGE);
        }
    }

    public void refreshData() {
        cmbPatient.removeAllItems();
        for (Animal a : animalService.getAllAnimals()) {
            cmbPatient.addItem(a);
        }
        refreshViews();
    }

    public void refreshViews() {
        LocalDate day;
        try {
            day = LocalDate.parse(txtDate.getText().trim());
        } catch (Exception e) {
            day = LocalDate.now();
            txtDate.setText(day.toString());
        }

        tableModel.setRowCount(0);
        List<SurgicalBooking> daily = operatingTableService.getDailyTableSchedule(day);
        for (SurgicalBooking b : daily) {
            String badge = b.isEmergencyCodeRed()
                    ? "🚨 URGENZA CODICE ROSSO"
                    : ("IMPATTATO_DA_URGENZA".equals(b.getStatus()) ? "⚠️ DA RIPROGRAMMARE" : "✓ PRENOTATO");
            tableModel.addRow(new Object[]{
                    b.getId(),
                    b.getStartDateTime().format(TIME_FMT) + " - " + b.getEndDateTime().format(TIME_FMT),
                    badge,
                    b.getAnimalName(),
                    Veterinarian.fromId(b.getVeterinarianId()).getFullName(),
                    b.getProcedureName(),
                    b.getClinicalNotes()
            });
        }

        List<SurgicalBooking> weekly = operatingTableService.getWeeklyTableSchedule(day);
        StringBuilder sb = new StringBuilder();
        sb.append("Occupazione Sala Operatoria nei 7 giorni dal ").append(day)
          .append(" al ").append(day.plusDays(6))
          .append(" (Totale interventi: ").append(weekly.size()).append("):\n");
        for (SurgicalBooking b : weekly) {
            sb.append(" • ").append(b.getStartDateTime().toLocalDate())
              .append(" [").append(b.getStartDateTime().format(TIME_FMT))
              .append("-").append(b.getEndDateTime().format(TIME_FMT)).append("] ")
              .append(b.isEmergencyCodeRed() ? "[CODICE ROSSO] " : "[" + b.getStatus() + "] ")
              .append("Paziente: ").append(b.getAnimalName())
              .append(" | ").append(Veterinarian.fromId(b.getVeterinarianId()).getFullName())
              .append(" | ").append(b.getProcedureName()).append("\n");
        }
        weeklyArea.setText(sb.toString());
    }

    public void setOnScheduleChangedCallback(Runnable callback) {
        this.onScheduleChangedCallback = callback;
    }
}
