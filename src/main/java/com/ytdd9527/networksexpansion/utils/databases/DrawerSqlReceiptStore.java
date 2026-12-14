package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * SQLite-owned receipt primitive. Exact before/after receipt and template CAS
 * share one transaction in the existing main database. Rollback restores both;
 * commit retains both. Caller owns the exclusive lease, live grant, checked
 * transaction and primary-thread semantic proof.
 */
final class DrawerSqlReceiptStore {
    static final String PASS_TABLE = "NetworksDoctorPass";
    static final String BATCH_TABLE = "NetworksDoctorBatch";
    static final String PASS_DDL = "CREATE TABLE NetworksDoctorPass ("
        + "Authorization TEXT PRIMARY KEY NOT NULL,DatabaseIdentity TEXT NOT NULL,Baseline TEXT NOT NULL,FinalLedger TEXT NOT NULL,"
        + "State INTEGER NOT NULL CHECK(State IN (0,1)),"
        + "ReceiptCount INTEGER NOT NULL CHECK(ReceiptCount BETWEEN 0 AND 1024)) WITHOUT ROWID";
    static final String BATCH_DDL = "CREATE TABLE NetworksDoctorBatch ("
        + "Authorization TEXT NOT NULL,Ordinal INTEGER NOT NULL CHECK(Ordinal BETWEEN 0 AND 1023),"
        + "BeforeLedger TEXT NOT NULL,AfterLedger TEXT NOT NULL,Digest TEXT NOT NULL,Payload BLOB NOT NULL,"
        + "PRIMARY KEY(Authorization,Ordinal),"
        + "FOREIGN KEY(Authorization) REFERENCES NetworksDoctorPass(Authorization)) WITHOUT ROWID";
    private static final int MAX_BATCHES = 1024;
    private static final long MAX_ARCHIVE_BYTES = 256L * 1024 * 1024;
    private static final long MAX_ACTIVE_BYTES = 64L * 1024 * 1024;
    private static final int MAX_PAYLOAD = 32 * 1024 * 1024;

    record Pass(String authorization, String baseline, String finalLedger, boolean ownerVerified,
            int receiptCount, List<DrawerTextureRowUpdate.Change> changes) {
        Pass {
            changes = List.copyOf(changes);
        }
    }

    private DrawerSqlReceiptStore() { }

    static Pass beginOrResume(Connection c, Path db, Path amounts, Path templates, String authorization,
            BooleanSupplier owned) throws SQLException, IOException {
        requireDigest(authorization);
        requireOwner(c, owned);
        DrawerTextureStartupGuard.requireClear(db.getParent());
        String identity = DrawerTextureReceipt.requireSqlDatabase(c, db);
        initialize(c);
        admit(c, db, amounts, templates, owned);
        requireOtherPassAbsent(c, authorization);
        requireArchived(c);
        var existing = load(c, db, authorization, owned);
        if (existing != null) return existing;
        try (var sql = c.createStatement();
             var rows = sql.executeQuery("SELECT count(*) FROM main.NetworksDoctorPass")) {
            if (!rows.next() || rows.getLong(1) >= MAX_BATCHES) {
                throw new SQLException("SQL drawer pass archive limit reached; preserve evidence");
            }
        }
        String fingerprint = DrawerTextureReceipt.snapshot(c, List.of());
        try (var sql = c.prepareStatement(
                "INSERT INTO main.NetworksDoctorPass (Authorization,DatabaseIdentity,Baseline,FinalLedger,State,ReceiptCount)"
                + " VALUES (?,?,?,?,0,0)")) {
            sql.setString(1, authorization);
            sql.setString(2, identity);
            sql.setString(3, fingerprint);
            sql.setString(4, fingerprint);
            requireOne(sql.executeUpdate(), "Could not create original drawer SQL pass");
        }
        requireOwner(c, owned);
        return new Pass(authorization, fingerprint, fingerprint, false, 0, List.of());
    }

    /** Only a freshly reviewed exact batch may enter. No implicit commit. */
    static Pass append(Connection c, Path db, Path amounts, Path templates, String authorization,
            String expectedLedger, List<DrawerTextureRowUpdate.Change> approved, BooleanSupplier owned)
            throws SQLException, IOException {
        requireDigest(authorization);
        requireDigest(expectedLedger);
        admit(c, db, amounts, templates, owned);
        requireOtherPassAbsent(c, authorization);
        var pass = requirePass(c, db, authorization, owned);
        approved = List.copyOf(approved);
        if (pass.ownerVerified() || !pass.finalLedger().equals(expectedLedger)
                || pass.receiptCount() >= MAX_BATCHES || approved.isEmpty()) {
            throw new SQLException("Drawer SQL batch does not belong to active reviewed ledger");
        }
        var ids = new HashSet<String>();
        for (var change : pass.changes()) ids.add(change.id());
        for (var change : approved) {
            if (!ids.add(change.id())) throw new SQLException("Drawer SQL receipt repeated an item ID");
        }
        byte[] payload = DrawerTextureReceipt.sqlPayload(c, db, authorization, approved);
        var decoded = DrawerTextureReceipt.sqlEvidence(c, db, authorization, payload);
        if (!decoded.beforeLedger().equals(expectedLedger) || !decoded.changes().equals(approved)) {
            throw new SQLException("Drawer SQL canonical receipt differs from authorized batch");
        }
        requireBudget(c, payload.length, authorization);
        var savepoint = c.setSavepoint();
        try {
            requireOwner(c, owned);
            DrawerTextureRowUpdate.applyInTransaction(c, approved, true);
            DrawerTextureAdmission.requireTemplateBudget(c, 0);
            requireOwner(c, owned);
            var next = new ArrayList<>(pass.changes());
            next.addAll(approved);
            String after = DrawerTextureReceipt.snapshot(c, List.of());
            if (!pass.baseline().equals(DrawerTextureReceipt.snapshot(c, next))) {
                throw new SQLException("Drawer SQL mutation changed original ledger");
            }
            try (var sql = c.prepareStatement("INSERT INTO main.NetworksDoctorBatch "
                    + "(Authorization,Ordinal,BeforeLedger,AfterLedger,Digest,Payload) VALUES (?,?,?,?,?,?)")) {
                sql.setString(1, authorization);
                sql.setInt(2, pass.receiptCount());
                sql.setString(3, expectedLedger);
                sql.setString(4, after);
                sql.setString(5, digest(payload));
                sql.setBytes(6, payload);
                requireOne(sql.executeUpdate(), "Drawer SQL receipt insertion differs");
            }
            try (var sql = c.prepareStatement("UPDATE main.NetworksDoctorPass SET FinalLedger=?,ReceiptCount=? "
                    + "WHERE Authorization=? AND State=0 AND FinalLedger=? AND ReceiptCount=?")) {
                sql.setString(1, after);
                sql.setInt(2, pass.receiptCount() + 1);
                sql.setString(3, authorization);
                sql.setString(4, expectedLedger);
                sql.setInt(5, pass.receiptCount());
                requireOne(sql.executeUpdate(), "Drawer SQL pass changed before publication");
            }
            requireOwner(c, owned);
            admit(c, db, amounts, templates, owned);
            var verified = requirePass(c, db, authorization, owned);
            if (verified.ownerVerified() || !verified.finalLedger().equals(after)
                    || !verified.changes().equals(next) || verified.receiptCount() != pass.receiptCount() + 1) {
                throw new SQLException("Drawer SQL receipt and new ledger did not agree");
            }
            c.releaseSavepoint(savepoint);
            return verified;
        } catch (SQLException | IOException | RuntimeException | Error failure) {
            try {
                c.rollback(savepoint);
                c.releaseSavepoint(savepoint);
            } catch (SQLException | RuntimeException | Error rollback) {
                if (rollback != failure) failure.addSuppressed(rollback);
            }
            throw failure; // Caller MUST abort the outer transaction.
        }
    }

    /** Only after full semantic coverage. This is owner proof, NOT core acknowledgement. */
    static Pass markOwnerVerified(Connection c, Path db, Path amounts, Path templates,
            String authorization, String finalLedger, BooleanSupplier owned) throws SQLException, IOException {
        requireDigest(authorization);
        requireDigest(finalLedger);
        admit(c, db, amounts, templates, owned);
        requireOtherPassAbsent(c, authorization);
        var pass = requirePass(c, db, authorization, owned);
        if (!pass.finalLedger().equals(finalLedger)) throw new SQLException("Drawer SQL final ledger differs");
        if (!pass.ownerVerified()) {
            requireOwner(c, owned);
            try (var sql = c.prepareStatement("UPDATE main.NetworksDoctorPass SET State=1 "
                    + "WHERE Authorization=? AND State=0 AND FinalLedger=? AND ReceiptCount=?")) {
                sql.setString(1, authorization);
                sql.setString(2, finalLedger);
                sql.setInt(3, pass.receiptCount());
                requireOne(sql.executeUpdate(), "Drawer SQL owner verification CAS refused");
            }
        }
        var after = requirePass(c, db, authorization, owned);
        if (!after.ownerVerified() || !after.finalLedger().equals(finalLedger)
                || !after.changes().equals(pass.changes())) {
            throw new SQLException("Drawer SQL owner verification did not persist exact proof");
        }
        requireOwner(c, owned);
        return after;
    }

    /** Fresh independent connection for live same-grant recovery/verification only. */
    static Pass verify(Connection c, Path db, Path amounts, Path templates, String authorization,
            BooleanSupplier owned) throws SQLException, IOException {
        requireDigest(authorization);
        admit(c, db, amounts, templates, owned);
        requireOtherPassAbsent(c, authorization);
        return requirePass(c, db, authorization, owned);
    }

    /** Classify a restart before permitting another write, including an empty pass. */
    static Pass existing(Connection c, Path db, String authorization, BooleanSupplier owned)
            throws SQLException, IOException {
        requireDigest(authorization);
        requireOwner(c, owned);
        DrawerTextureReceipt.requireSqlDatabase(c, db);
        DrawerTextureStartupGuard.requireClear(db.getParent());
        if (!hasReceiptObjects(c)) return null;
        admit(c, db, DrawerRecoveryJournal.pathFor(db.getParent()),
            DrawerTemplateJournal.pathFor(db.getParent()), owned);
        requireOtherPassAbsent(c, authorization);
        return load(c, db, authorization, owned);
    }

    static boolean hasReceiptObjects(Connection c) throws SQLException {
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT 1 FROM main.sqlite_master WHERE name COLLATE NOCASE IN "
                + "('NetworksDoctorPass','NetworksDoctorBatch') LIMIT 1")) {
            return rows.next();
        }
    }

    /** No historic ledger comparison here. A verified archive may predate legitimate play. */
    static void requireClear(Connection c) throws SQLException {
        DrawerTextureSchemaGuard.requireSupported(c, true);
        requireBudget(c, 0, null);
        requireConsistentHeaders(c);
        try (var sql = c.createStatement();
             var result = sql.executeQuery("SELECT 1 FROM main.NetworksDoctorPass WHERE State<>1 LIMIT 1")) {
            if (result.next()) throw new SQLException("Unverified drawer SQL pass; ordinary startup refused");
        }
        requireArchived(c);
    }

    /** Caller has already checked schema, archive bounds, header types and ordinal coverage. */
    static void requireArchived(Connection c) throws SQLException {
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT p.Authorization,p.DatabaseIdentity,p.Baseline,p.FinalLedger,p.ReceiptCount,"
                + "b.Ordinal,b.BeforeLedger,b.AfterLedger,b.Digest,b.Payload FROM main.NetworksDoctorPass p "
                + "LEFT JOIN main.NetworksDoctorBatch b ON p.Authorization=b.Authorization "
                + "WHERE p.State=1 ORDER BY p.Authorization,b.Ordinal")) {
            String previous = null;
            var ids = new HashSet<String>();
            while (rows.next()) {
                int count = rows.getInt(5);
                int ordinal = rows.getInt(6);
                if (ordinal == 0) {
                    previous = rows.getString(3);
                    ids.clear();
                }
                if (count > 0) {
                    byte[] bytes = rows.getBytes(10);
                    if (!digest(bytes).equals(rows.getString(9)) || !rows.getString(7).equals(previous)) {
                        throw new SQLException("Archived drawer SQL sequence or checksum differs");
                    }
                    try {
                        var evidence = DrawerTextureReceipt.archivedEvidence(rows.getString(2), rows.getString(1), bytes);
                        if (!evidence.beforeLedger().equals(previous)) throw new SQLException("Wrong archived ledger");
                        for (var change : evidence.changes()) {
                            if (!ids.add(change.id()) || ids.size() > DrawerTextureAdmission.MAX_TEMPLATES) {
                                throw new SQLException("Invalid archived drawer SQL item sequence");
                            }
                        }
                    } catch (IOException invalid) {
                        throw new SQLException("Unreadable archived drawer SQL proof", invalid);
                    }
                    previous = rows.getString(8);
                }
                if (ordinal + 1 >= count && !rows.getString(4).equals(previous)) {
                    throw new SQLException("Archived drawer SQL final ledger differs");
                }
            }
        }
    }

    private static void initialize(Connection c) throws SQLException {
        int found;
        try (var sql = c.createStatement();
             var rows = sql.executeQuery("SELECT count(*) FROM main.sqlite_master WHERE name IN "
                 + "('NetworksDoctorPass','NetworksDoctorBatch')")) {
            if (!rows.next()) throw new SQLException("Missing SQL drawer schema observation");
            found = rows.getInt(1);
        }
        if (found == 0) {
            DrawerTextureSchemaGuard.requireSupported(c);
            try (var sql = c.createStatement()) {
                sql.execute(PASS_DDL);
                sql.execute(BATCH_DDL);
            }
        } else if (found != 2) {
            throw new SQLException("Partial SQL drawer receipt schema");
        }
        DrawerTextureSchemaGuard.requireSupported(c, true);
    }

    private static void admit(Connection c, Path db, Path amounts, Path templates,
            BooleanSupplier owned) throws SQLException, IOException {
        requireOwner(c, owned);
        DrawerTextureReceipt.requireSqlDatabase(c, db);
        DrawerMaintenanceCompletionFence.requireClear(db.getParent());
        DrawerTextureStartupGuard.requireClear(db.getParent());
        DrawerTextureAdmission.requireSupported(c, amounts, templates, true);
        requireBudget(c, 0, null);
        requireConsistentHeaders(c);
        requireOwner(c, owned);
    }

    private static void requireConsistentHeaders(Connection c) throws SQLException {
        // Bound blobs and text before any JDBC string conversion, including malformed NULs.
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT 1 FROM main.NetworksDoctorPass WHERE typeof(DatabaseIdentity)<>'text'"
                + " OR length(CAST(DatabaseIdentity AS BLOB))<>64 OR DatabaseIdentity GLOB '*[^0-9a-f]*'"
                + " OR instr(DatabaseIdentity,char(0))>0 OR length(CAST(Authorization AS BLOB))<>64"
                + " OR length(CAST(Baseline AS BLOB))<>64 OR length(CAST(FinalLedger AS BLOB))<>64 LIMIT 1")) {
            if (rows.next()) throw new SQLException("Malformed SQL drawer pass identity");
        }
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT Authorization,Baseline,FinalLedger,State,ReceiptCount,"
                + "typeof(Authorization),typeof(Baseline),typeof(FinalLedger),typeof(State),typeof(ReceiptCount)"
                + " FROM main.NetworksDoctorPass")) {
            int count = 0;
            while (rows.next()) {
                if (++count > MAX_BATCHES || !isDigest(rows.getString(1)) || !isDigest(rows.getString(2))
                        || !isDigest(rows.getString(3)) || rows.getLong(4) < 0 || rows.getLong(4) > 1
                        || rows.getLong(5) < 0 || rows.getLong(5) > MAX_BATCHES
                        || !"text".equals(rows.getString(6)) || !"text".equals(rows.getString(7))
                        || !"text".equals(rows.getString(8)) || !"integer".equals(rows.getString(9))
                        || !"integer".equals(rows.getString(10))) {
                    throw new SQLException("Malformed SQL drawer pass header");
                }
            }
        }
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT 1 FROM main.NetworksDoctorBatch b LEFT JOIN main.NetworksDoctorPass p"
                + " ON p.Authorization=b.Authorization WHERE p.Authorization IS NULL"
                + " OR typeof(b.Ordinal)<>'integer' OR b.Ordinal<0 OR b.Ordinal>=p.ReceiptCount"
                + " OR typeof(b.Payload)<>'blob' OR typeof(b.Digest)<>'text'"
                + " OR length(b.Payload)=0 OR length(CAST(b.Digest AS BLOB))<>64"
                + " OR typeof(b.BeforeLedger)<>'text' OR length(CAST(b.BeforeLedger AS BLOB))<>64"
                + " OR typeof(b.AfterLedger)<>'text' OR length(CAST(b.AfterLedger AS BLOB))<>64 LIMIT 1")) {
            if (rows.next()) throw new SQLException("Malformed or orphan SQL drawer receipt header");
        }
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT 1 FROM main.NetworksDoctorPass p WHERE p.ReceiptCount <> "
                + "(SELECT count(*) FROM main.NetworksDoctorBatch b WHERE b.Authorization=p.Authorization) LIMIT 1")) {
            if (rows.next()) throw new SQLException("Incomplete SQL drawer receipt sequence");
        }
    }

    private static void requireOtherPassAbsent(Connection c, String authorization) throws SQLException {
        try (var sql = c.prepareStatement("SELECT 1 FROM main.NetworksDoctorPass "
                + "WHERE State=0 AND Authorization<>? LIMIT 1")) {
            sql.setString(1, authorization);
            try (var rows = sql.executeQuery()) {
                if (rows.next()) throw new SQLException("Another original drawer SQL pass is unresolved");
            }
        }
    }

    private static Pass requirePass(Connection c, Path db, String authorization, BooleanSupplier owned)
            throws SQLException, IOException {
        var result = load(c, db, authorization, owned);
        if (result == null) throw new SQLException("Original drawer SQL pass unavailable");
        return result;
    }

    private static Pass load(Connection c, Path db, String authorization, BooleanSupplier owned)
            throws SQLException, IOException {
        requireOwner(c, owned);
        requireBudget(c, 0, authorization);
        String baseline;
        String finalLedger;
        int state;
        int count;
        try (var sql = c.prepareStatement("SELECT Baseline,FinalLedger,State,ReceiptCount,DatabaseIdentity "
                + "FROM main.NetworksDoctorPass WHERE Authorization=?")) {
            sql.setString(1, authorization);
            try (var rows = sql.executeQuery()) {
                if (!rows.next()) return null;
                if (!DrawerTextureReceipt.requireSqlDatabase(c, db).equals(rows.getString(5))) {
                    throw new SQLException("Original SQL drawer pass belongs to a different file");
                }
                baseline = rows.getString(1);
                finalLedger = rows.getString(2);
                state = rows.getInt(3);
                count = rows.getInt(4);
                if (rows.next()) throw new SQLException("Duplicate drawer SQL pass");
            }
        }
        requireDigest(baseline);
        requireDigest(finalLedger);
        var changes = new ArrayList<DrawerTextureRowUpdate.Change>();
        var ids = new HashSet<String>();
        int ordinal = 0;
        String previous = baseline;
        try (var sql = c.prepareStatement("SELECT Ordinal,BeforeLedger,AfterLedger,Digest,Payload "
                + "FROM main.NetworksDoctorBatch WHERE Authorization=? ORDER BY Ordinal")) {
            sql.setString(1, authorization);
            try (var rows = sql.executeQuery()) {
                while (rows.next()) {
                    requireOwner(c, owned);
                    byte[] bytes = rows.getBytes(5);
                    String before = rows.getString(2);
                    String after = rows.getString(3);
                    requireDigest(before);
                    requireDigest(after);
                    if (rows.getInt(1) != ordinal++ || !previous.equals(before)
                            || bytes == null || bytes.length == 0 || bytes.length > MAX_PAYLOAD
                            || !digest(bytes).equals(rows.getString(4))) {
                        throw new SQLException("Drawer SQL receipt sequence or checksum differs");
                    }
                    var evidence = DrawerTextureReceipt.sqlEvidence(c, db, authorization, bytes);
                    if (!before.equals(evidence.beforeLedger())
                            || DrawerTextureRowUpdate.inspectInTransaction(c, evidence.changes(), true)
                                != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
                        throw new SQLException("Drawer SQL receipt disagrees with actual committed rows");
                    }
                    for (var change : evidence.changes()) {
                        if (!ids.add(change.id())) throw new SQLException("Overlapping SQL drawer receipt identities");
                        changes.add(change);
                    }
                    previous = after;
                }
            }
        }
        if (ordinal != count || !previous.equals(finalLedger)
                || !baseline.equals(DrawerTextureReceipt.snapshot(c, changes))
                || !finalLedger.equals(DrawerTextureReceipt.snapshot(c, List.of()))) {
            throw new SQLException("Drawer SQL receipt chain or full ledger changed");
        }
        requireOwner(c, owned);
        return new Pass(authorization, baseline, finalLedger, state == 1, count, changes);
    }

    private static void requireBudget(Connection c, int proposed, String authorization) throws SQLException {
        if (proposed < 0 || proposed > MAX_PAYLOAD) throw new SQLException("Invalid SQL receipt payload size");
        try (var sql = c.createStatement(); var rows = sql.executeQuery(
                "SELECT count(*),coalesce(sum(length(Payload)),0),coalesce(max(length(Payload)),0)"
                + " FROM main.NetworksDoctorBatch")) {
            if (!rows.next() || rows.getLong(1) > MAX_BATCHES - (proposed > 0 ? 1 : 0)
                    || rows.getLong(2) > MAX_ARCHIVE_BYTES - proposed || rows.getLong(3) > MAX_PAYLOAD) {
                throw new SQLException("SQL drawer receipt archive limit reached; preserve evidence");
            }
        }
        if (authorization != null) {
            try (var sql = c.prepareStatement("SELECT coalesce(sum(length(Payload)),0) FROM main.NetworksDoctorBatch"
                    + " WHERE Authorization=?")) {
                sql.setString(1, authorization);
                try (var rows = sql.executeQuery()) {
                    if (!rows.next() || rows.getLong(1) > MAX_ACTIVE_BYTES - proposed) {
                        throw new SQLException("SQL drawer active receipt memory limit reached");
                    }
                }
            }
        }
    }

    private static void requireOwner(Connection c, BooleanSupplier owned) throws SQLException {
        Objects.requireNonNull(owned);
        if (c.getAutoCommit() || Thread.currentThread().isInterrupted() || !owned.getAsBoolean()) {
            throw new SQLException("Drawer SQL receipt lost caller transaction or original owner");
        }
    }

    private static void requireOne(int count, String reason) throws SQLException {
        if (count != 1) throw new SQLException(reason);
    }

    private static boolean isDigest(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static void requireDigest(String value) throws SQLException {
        if (!isDigest(value)) throw new SQLException("Invalid drawer SQL receipt fingerprint");
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
