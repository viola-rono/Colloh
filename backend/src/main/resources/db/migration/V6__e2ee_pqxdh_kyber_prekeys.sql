ALTER TABLE e2ee_device_bundles
    ADD COLUMN IF NOT EXISTS kyber_prekey_id INT NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS kyber_prekey_b64 TEXT,
    ADD COLUMN IF NOT EXISTS kyber_prekey_sig_b64 TEXT;
