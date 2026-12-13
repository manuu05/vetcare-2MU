package it.univaq.vetcare.ui;

import it.univaq.vetcare.model.Animal;
import it.univaq.vetcare.model.ImpactedAppointmentProposal;
import it.univaq.vetcare.model.SurgicalBooking;
import it.univaq.vetcare.model.Veterinarian;
import it.univaq.vetcare.service.AnimalService;
import it.univaq.vetcare.service.EmergencyCodeRedService;
import it.univaq.vetcare.service.ReschedulingSummaryFormatter;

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
 * US-13 & US-14 (Sub-Task US14-2): Console GUI integrata per:
 * 1. Attivazione immediata di un'Urgenza Codice Rosso con prelazione su Tavolo Operatorio e Veterinario (US-13).
 * 2. Elenco degli appuntamenti compromessi e spostamento guidato con 1 click (US-14).
 */
public class EmergencyReschedulingPanel extends JPanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final EmergencyCodeRedService emergencyService;
    private final AnimalService animalService;
    private final ReschedulingSummaryFormatter summaryFormatter = new ReschedulingSummaryFormatter();

    private final JComboBox<Animal> cmbEmergencyPatient;
    private final JComboBox<Veterinarian> cmbDutyVet;
    private final JTextField txtEmergencyReason;
    private final JTextField txtDate;
    private final JTextField txtArrivalTime;
    private final JComboBox<Integer> cmbDuration;
    private final JTextField txtTriageNotes;

    private final DefaultTableModel proposalsModel;
    private final JTextArea logArea;
    private Runnable onEmergencyOrRescheduleCallback;

    public EmergencyReschedulingPanel(EmergencyCodeRedService emergencyService, AnimalService animalService) {
        this.emergencyService = emergencyService;
        this.animalService = animalService;

        setLayout(new BorderLayout(10, 10));
        setBorder(new EmptyBorder(10, 10, 10, 10));

        // 1. PANNELLO SUPERIORE: ATTIVAZIONE URGENZA CODICE ROSSO (US-13)
        JPanel triageBox = new JPanel(new BorderLayout(8, 8));
        triageBox.setBackground(new Color(254, 242, 242));
        triageBox.setBorder(new TitledBorder(
                "🚨 US-13: Triage Urgenza Codice Rosso (Prelazione Assoluta su Tavolo Operatorio Unico e Medico di Turno)"));

        JPanel grid = new JPanel(new GridLayout(0, 4, 8, 6));
        grid.setOpaque(false);
        cmbEmergencyPatient = new JComboBox<>();
        cmbDutyVet = new JComboBox<>(Veterinarian.values());
        txtEmergencyReason = new JTextField("Trauma stradale / Animale investito - Emorragia interna");
        txtDate = new JTextField(LocalDate.now().toString());
        txtArrivalTime = new JTextField("09:40");
        cmbDuration = new JComboBox<>(new Integer[]{60, 90, 110, 120});
        cmbDuration.setSelectedItem(110);
        txtTriageNotes = new JTextField("Codice Rosso salva-vita - accesso immediato sala chirurgica");

        grid.add(new JLabel("Paziente Critico *:"));
        grid.add(cmbEmergencyPatient);
        grid.add(new JLabel("Veterinario di Turno *:"));
        grid.add(cmbDutyVet);
        grid.add(new JLabel("Quadro Clinico Urgenza *:"));
        grid.add(txtEmergencyReason);
        grid.add(new JLabel("Durata Stimata (min) *:"));
        grid.add(cmbDuration);
        grid.add(new JLabel("Data (YYYY-MM-DD) *:"));
        grid.add(txtDate);
        grid.add(new JLabel("Ora Arrivo (HH:MM) *:"));
        grid.add(txtArrivalTime);
        grid.add(new JLabel("Note Triage:"));
        grid.add(txtTriageNotes);

        JButton btnActivateCodeRed = new JButton("🚨 ATTIVA URGENZA CODICE ROSSO (Prelazione Immediata)");
        btnActivateCodeRed.setBackground(new Color(185, 28, 28));
        btnActivateCodeRed.setForeground(Color.WHITE);
        btnActivateCodeRed.setFont(new Font("SansSerif", Font.BOLD, 13));
        btnActivateCodeRed.setOpaque(true);
        btnActivateCodeRed.addActionListener(e -> handleActivateEmergency());

        JPanel triageBtnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
        triageBtnRow.setOpaque(false);
        triageBtnRow.add(btnActivateCodeRed);

        triageBox.add(grid, BorderLayout.CENTER);
        triageBox.add(triageBtnRow, BorderLayout.SOUTH);

        // 2. PANNELLO CENTRALE: APPUNTAMENTI COMPROMESSI & RIPROGRAMMAZIONE GUIDATA 1-CLICK (US-14)
        JPanel reschedBox = new JPanel(new BorderLayout(6, 6));
        reschedBox.setBorder(new TitledBorder(
                "⚡ US-14: Appuntamenti Compromessi dall'Urgenza & Proposte di Riprogrammazione Guidata"));

        proposalsModel = new DefaultTableModel(
                new Object[]{
                        "Tipo", "Paziente", "Prestazione",
                        "Orario & Medico Originale",
                        "Nuovo Orario & Medico Proposto",
                        "Strategia Calcolata"
                }, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        JTable proposalsTable = new JTable(proposalsModel);
        proposalsTable.setRowHeight(26);

        JButton btnScanProposals = new JButton("Ricalcola Appuntamenti Compromessi");
        btnScanProposals.addActionListener(e -> refreshProposalsTable());

        JButton btnOneClickApply = new JButton("⚡ Sposta Tutti con 1 Click (Applica Riprogrammazione Guidata)");
        btnOneClickApply.setBackground(new Color(21, 128, 61));
        btnOneClickApply.setForeground(Color.WHITE);
        btnOneClickApply.setFont(new Font("SansSerif", Font.BOLD, 12));
        btnOneClickApply.setOpaque(true);
        btnOneClickApply.addActionListener(e -> handleOneClickReschedule());

        JPanel reschedActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
        reschedActions.add(btnScanProposals);
        reschedActions.add(btnOneClickApply);

        reschedBox.add(new JScrollPane(proposalsTable), BorderLayout.CENTER);
        reschedBox.add(reschedActions, BorderLayout.SOUTH);

        // 3. BOLLETTINO OPERATIVO SEGRETERIA
        logArea = new JTextArea(6, 80);
        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JPanel logBox = new JPanel(new BorderLayout());
        logBox.setBorder(new TitledBorder("Bollettino Operativo Segreteria (Comunicazione Clienti & Log Emergenze)"));
        logBox.add(new JScrollPane(logArea), BorderLayout.CENTER);

        JSplitPane centerSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, reschedBox, logBox);
        centerSplit.setResizeWeight(0.60);

        add(triageBox, BorderLayout.NORTH);
        add(centerSplit, BorderLayout.CENTER);
    }

    private void handleActivateEmergency() {
        Animal patient = (Animal) cmbEmergencyPatient.getSelectedItem();
        Veterinarian dutyVet = (Veterinarian) cmbDutyVet.getSelectedItem();
        Integer duration = (Integer) cmbDuration.getSelectedItem();
        if (patient == null || dutyVet == null || duration == null) {
            return;
        }
        try {
            LocalDate date = LocalDate.parse(txtDate.getText().trim());
            LocalTime time = LocalTime.parse(txtArrivalTime.getText().trim());
            LocalDateTime arrival = LocalDateTime.of(date, time);

            SurgicalBooking emergency = emergencyService.activateCodeRedEmergency(
                    patient.getId(),
                    dutyVet.getId(),
                    txtEmergencyReason.getText().trim(),
                    arrival,
                    duration,
                    txtTriageNotes.getText().trim()
            );

            List<ImpactedAppointmentProposal> impacted = refreshProposalsTable();
            if (onEmergencyOrRescheduleCallback != null) {
                onEmergencyOrRescheduleCallback.run();
            }

            logArea.setText("🚨 ATTIVATA URGENZA CODICE ROSSO #" + emergency.getId()
                    + " per " + patient.getName() + " (" + arrival.format(TIME_FMT)
                    + " -> " + emergency.getEndDateTime().format(TIME_FMT) + ") con " + dutyVet.getFullName()
                    + ".\nAppuntamenti programmati compromessi rilevati: " + impacted.size()
                    + ".\nPremi 'Sposta Tutti con 1 Click' per confermare la riprogrammazione guidata.");

            JOptionPane.showMessageDialog(this,
                    "Urgenza Codice Rosso attivata con priorità assoluta!\n"
                            + "Tavolo Operatorio Unico allocato a " + dutyVet.getFullName() + ".\n"
                            + "Appuntamenti compromessi da riprogrammare: " + impacted.size(),
                    "Codice Rosso Attivo (US-13)", JOptionPane.WARNING_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(),
                    "Errore Attivazione Urgenza", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void handleOneClickReschedule() {
        try {
            LocalDate date = LocalDate.parse(txtDate.getText().trim());
            List<ImpactedAppointmentProposal> applied = emergencyService.applyOneClickGuidedRescheduling(date);
            refreshProposalsTable();
            if (onEmergencyOrRescheduleCallback != null) {
                onEmergencyOrRescheduleCallback.run();
            }
            String bulletin = summaryFormatter.formatSecretaryBulletin(applied);
            logArea.setText(bulletin);
            JOptionPane.showMessageDialog(this,
                    applied.isEmpty()
                            ? "Nessun appuntamento compromesso in attesa di spostamento."
                            : "Riprogrammazione completata con successo per " + applied.size() + " appuntamenti!",
                    "Riprogrammazione Guidata 1-Click (US-14)", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(),
                    "Errore Riprogrammazione", JOptionPane.ERROR_MESSAGE);
        }
    }

    public void refreshData() {
        cmbEmergencyPatient.removeAllItems();
        for (Animal a : animalService.getAllAnimals()) {
            cmbEmergencyPatient.addItem(a);
        }
        refreshProposalsTable();
    }

    public List<ImpactedAppointmentProposal> refreshProposalsTable() {
        LocalDate date;
        try {
            date = LocalDate.parse(txtDate.getText().trim());
        } catch (Exception e) {
            date = LocalDate.now();
            txtDate.setText(date.toString());
        }
        proposalsModel.setRowCount(0);
        List<ImpactedAppointmentProposal> proposals = emergencyService.computeGuidedReschedulingProposals(date);
        for (ImpactedAppointmentProposal p : proposals) {
            String src = p.getSource() == ImpactedAppointmentProposal.RecordSource.SURGICAL_TABLE
                    ? "CHIRURGIA" : "VISITA";
            String orig = p.getOriginalStart().format(TIME_FMT) + "-" + p.getOriginalEnd().format(TIME_FMT)
                    + " (" + Veterinarian.fromId(p.getOriginalVetId()).getFullName() + ")";
            String prop = p.getProposedStart().format(DT_FMT) + "-" + p.getProposedEnd().format(TIME_FMT)
                    + " (" + Veterinarian.fromId(p.getProposedVetId()).getFullName() + ")";
            proposalsModel.addRow(new Object[]{
                    src, p.getAnimalName(), p.getDescriptionLabel(), orig, prop, p.getStrategyDescription()
            });
        }
        return proposals;
    }

    public void setOnEmergencyOrRescheduleCallback(Runnable callback) {
        this.onEmergencyOrRescheduleCallback = callback;
    }
}
