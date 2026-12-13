-- SPRINT 3 DDL MIGRATION (15 SP: US-12, US-13, US-14)

PRAGMA foreign_keys = ON;

-- 1. Prenotazione Esclusiva dell'Unico Tavolo Operatorio & Urgenze Codice Rosso (US-12 & US-13)
CREATE TABLE IF NOT EXISTS operating_table_bookings (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    animal_id INTEGER NOT NULL,
    veterinarian_id INTEGER NOT NULL CHECK (veterinarian_id IN (1, 2, 3)),
    procedure_name VARCHAR(160) NOT NULL,
    start_datetime VARCHAR(30) NOT NULL,
    end_datetime VARCHAR(30) NOT NULL,
    emergency_code_red INTEGER NOT NULL DEFAULT 0 CHECK (emergency_code_red IN (0, 1)),
    clinical_notes TEXT,
    status VARCHAR(40) NOT NULL DEFAULT 'PRENOTATO',
    FOREIGN KEY (animal_id) REFERENCES animals(id) ON DELETE CASCADE
);
