-- Fix: tc_user_task.taskid foreign key -> ON DELETE CASCADE
--
-- Masalah:
--   FK "fk_user_task_task" di DB produksi dibuat manual TANPA ON DELETE CASCADE
--   (conconfdeltype = 'a' / NO ACTION), sehingga menghapus Task gagal dengan:
--     ERROR: update or delete on table "tc_tasks" violates foreign key constraint
--            "fk_user_task_task" on table "tc_user_task"
--
-- Target:
--   Menyamakan DB dengan schema repo (schema/changelog-7.0.xml) yang memakai
--   ON DELETE CASCADE, supaya setiap task yang dihapus otomatis membersihkan
--   baris tc_user_task-nya.
--
-- CARA PAKAI:
--   1. BACKUP dulu (lihat langkah 0).
--   2. Jalankan STEP 1 untuk MELIHAT keadaan. Jangan ubah apa pun.
--   3. Baca hasilnya. Ikuti instruksi sesuai hasil.
--   4. Jalankan STEP 2 hanya jika STEP 1 sudah aman.
--
-- CATATAN:
--   - Semua STEP 2 dibungkus transaksi; kalau ada error, ROLLBACK otomatis.
--   - Jalankan sebagai user yang punya hak ALTER pada tabel (traccaruser).


-- =====================================================================
-- STEP 0: BACKUP (jalankan di shell, BUKAN di SQL editor)
-- =====================================================================
-- pg_dump -h 192.168.0.141 -p 9999 -U traccaruser -d traccar -F c -f traccar_backup.dump
--
-- Kalau tidak ada pg_dump, pakai GUI (DBeaver/pgAdmin):
--   klik kanan database "traccar" -> Backup / Dump -> simpan .dump


-- =====================================================================
-- STEP 1: VERIFIKASI (read-only, jangan ada yang diubah)
-- =====================================================================

-- 1a. Cek definisi FK saat ini (harus memperlihatkan fk_user_task_task = NO ACTION)
SELECT con.conname                                        AS constraint_name,
       CASE con.confdeltype
         WHEN 'a' THEN 'NO ACTION'
         WHEN 'r' THEN 'RESTRICT'
         WHEN 'c' THEN 'CASCADE'
         WHEN 'n' THEN 'SET NULL'
         WHEN 'd' THEN 'SET DEFAULT'
         ELSE con.confdeltype::text
       END                                                AS on_delete
FROM pg_constraint con
JOIN pg_class rel ON rel.oid = con.conrelid
JOIN pg_class ref ON ref.oid = con.confrelid
WHERE rel.relname = 'tc_user_task'
  AND ref.relname = 'tc_tasks';

-- 1b. Cek data YATIM: baris tc_user_task yang menunjuk task yang tidak ada.
--     HASIL HARUS 0. Kalau bukan 0, JANGAN lanjut ke STEP 2,
--     jalankan STEP 1c dulu untuk membersihkannya.
SELECT COUNT(*) AS orphan_rows
FROM tc_user_task ut
LEFT JOIN tc_tasks t ON t.id = ut.taskid
WHERE t.id IS NULL;

-- 1c. (HANYA jika 1b > 0) Hapus baris yatim sebelum menambah CASCADE.
--     Uncomment dan jalankan kalau 1b menunjukkan angka > 0.
-- DELETE FROM tc_user_task ut
-- WHERE NOT EXISTS (SELECT 1 FROM tc_tasks t WHERE t.id = ut.taskid);


-- =====================================================================
-- STEP 2: TERAPKAN PERBAIKAN (ubah struktur)
-- =====================================================================
BEGIN;

ALTER TABLE tc_user_task DROP CONSTRAINT fk_user_task_task;

ALTER TABLE tc_user_task ADD CONSTRAINT fk_user_task_task
    FOREIGN KEY (taskid) REFERENCES tc_tasks(id) ON DELETE CASCADE;

-- 2a. Verifikasi ulang di dalam transaksi: harus muncul CASCADE
SELECT con.conname AS constraint_name,
       CASE con.confdeltype
         WHEN 'c' THEN 'CASCADE'
         ELSE 'NOT CASCADE - ROLLBACK!'
       END AS on_delete
FROM pg_constraint con
JOIN pg_class rel ON rel.oid = con.conrelid
JOIN pg_class ref ON ref.oid = con.confrelid
WHERE rel.relname = 'tc_user_task'
  AND ref.relname = 'tc_tasks';

-- Kalau baris di atas menunjukkan "CASCADE", simpan perubahan:
COMMIT;

-- Kalau menunjukkan selain CASCADE, batalkan:
-- ROLLBACK;


-- =====================================================================
-- STEP 3 (OPSIONAL): Cek FK lain yang mungkin bernasib sama
-- =====================================================================
-- Skema repo memakai CASCADE untuk banyak relasi. Bandingkan DB produksi
-- dengan daftar di bawah; yang 'NO ACTION' padahal seharusnya 'CASCADE'
-- adalah masalah serupa (contoh: hapus User yang masih punya Task/Device).
SELECT rel.relname AS table_name,
       con.conname AS constraint_name,
       ref.relname AS referenced_table,
       CASE con.confdeltype
         WHEN 'a' THEN 'NO ACTION'
         WHEN 'r' THEN 'RESTRICT'
         WHEN 'c' THEN 'CASCADE'
         WHEN 'n' THEN 'SET NULL'
         WHEN 'd' THEN 'SET DEFAULT'
         ELSE con.confdeltype::text
       END AS on_delete
FROM pg_constraint con
JOIN pg_class rel ON rel.oid = con.conrelid
JOIN pg_class ref ON ref.oid = con.confrelid
WHERE con.contype = 'f'
ORDER BY rel.relname, con.conname;
