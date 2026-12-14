package com.ytdd9527.networksexpansion.utils.databases;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Durable, read-only preparation and recovery classification for a future
 * exclusive pre-hydration drawer texture migration. No automatic replay,
 * receipt removal, item serialization, or authorization grant. The narrow
 * apply method only binds the existing compare-and-swap to a prepared receipt;
 * the caller must own the database, directory and transaction throughout.
 */
final class DrawerTextureReceipt {
    static final String FILE_NAME = DrawerTextureStartupGuard.FILE_NAME;
    private static final String HEADER = "# Networks drawer numeric texture receipt v1";
    private static final String FOLDED_HEADER = "# Networks drawer numeric texture receipt v2";
    private static final int MAX_ROWS = 128;
    private static final int MAX_FIELD = 1024 * 1024;
    private static final int MAX_ENCODED_FIELD = ((MAX_FIELD + 2) / 3) * 4;
    private static final int MAX_BYTES = 32 * 1024 * 1024;

    private record DatabaseIdentity(String path, String fileKey) { }
    private record Receipt(DatabaseIdentity database, String authorization, String snapshot,
                           List<DrawerTextureRowUpdate.Change> changes) { }

    private DrawerTextureReceipt() { }

    /**
     * Establish a durable before/after receipt before the caller is permitted
     * to attempt a row update. Neither this method nor inspect writes SQL.
     * Existing or partially written receipts are never overwritten.
     */
    static void prepare(Connection connection, Path database, Path journal,
                        Path amountJournal, Path templateJournal, String authorization,
                        List<DrawerTextureRowUpdate.Change> proposed) throws SQLException, IOException {
        Path target = receiptPath(journal);
        requireAbsent(target);
        DrawerTextureAdmission.requireSupported(connection, amountJournal, templateJournal);
        var changes = checkedChanges(proposed);
        var identity = databaseIdentity(connection, database);
        requireAuthorization(authorization);
        if (DrawerTextureRowUpdate.inspectInTransaction(connection, changes)
            != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE) {
            throw new SQLException("Drawer receipt preparation requires all exact before rows");
        }
        var receipt = new Receipt(identity, authorization, snapshot(connection, changes), changes);
        byte[] payload = encode(receipt);
        DrawerTextureReceiptFiles.publish(target, payload);
        // A successful filesystem return alone does not authorize a mutation.
        // Read the actual receipt and recheck the transaction before returning.
        if (inspect(connection, database, target, amountJournal, templateJournal, authorization)
            != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE) {
            throw new SQLException("Drawer receipt preparation no longer owns its before rows");
        }
    }

    /**
     * A result classifies a retained receipt only. ALL_AFTER is not authority
     * to delete it; ALL_BEFORE is not authority to reapply it. Any different
     * database, authorization, ownership, ledger or other template defers.
     */
    static DrawerTextureRowUpdate.ReceiptState inspect(
        Connection connection, Path database, Path journal, Path amountJournal,
        Path templateJournal, String authorization) throws SQLException, IOException {
        return classify(connection, inspectableReceipt(connection, database, journal, amountJournal, templateJournal,
            authorization));
    }

    /** Exact current batch proof for archival only; no mutation, replay or cross-grant recovery. */
    static byte[] verifiedCommittedPayload(Connection connection, Path database, Path journal,
            Path amountJournal, Path templateJournal, String authorization,
            List<DrawerTextureRowUpdate.Change> authorized) throws SQLException, IOException {
        Receipt receipt = inspectableReceipt(connection, database, journal, amountJournal, templateJournal, authorization);
        if (!receipt.changes().equals(checkedChanges(authorized))
            || classify(connection, receipt) != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
            throw new SQLException("Drawer receipt does not prove the exact committed batch");
        }
        // read() verified canonical encoding and the exact receipt checksum.
        return encode(receipt);
    }

    /** Interrupted recovery requires a fresh database proof, not merely matching archive bytes. */
    static byte[] verifiedInterruptedCommittedPayload(Connection connection, Path database, Path journal,
            Path amountJournal, Path templateJournal, String authorization, boolean activePresent)
            throws SQLException, IOException {
        return verifiedInterruptedPayload(connection, database, journal, amountJournal, templateJournal,
            authorization, activePresent, DrawerTextureRowUpdate.ReceiptState.ALL_AFTER);
    }

    /** A complete temporary publication receipt must still prove the untouched ledger. */
    static byte[] verifiedInterruptedBeforePayload(Connection connection, Path database, Path journal,
            Path amountJournal, Path templateJournal, String authorization) throws SQLException, IOException {
        Path target = receiptPath(journal);
        return verifiedInterruptedPayload(connection, database, target, amountJournal, templateJournal,
            authorization, !Files.notExists(target, LinkOption.NOFOLLOW_LINKS),
            DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE);
    }

    private static byte[] verifiedInterruptedPayload(Connection connection, Path database, Path journal,
            Path amountJournal, Path templateJournal, String authorization, boolean activePresent,
            DrawerTextureRowUpdate.ReceiptState expected) throws SQLException, IOException {
        Receipt receipt = inspectableInterruptedReceipt(connection, database, journal, amountJournal,
            templateJournal, authorization, activePresent);
        if (classify(connection, receipt) != expected) {
            throw new SQLException("Interrupted drawer receipt does not prove " + expected);
        }
        return encode(receipt);
    }

    /** Query-only classification; no archive action, SQL update or replay. */
    static DrawerTextureRowUpdate.ReceiptState inspectInterrupted(Connection connection, Path database,
            Path journal, Path amountJournal, Path templateJournal, String authorization, boolean activePresent)
            throws SQLException, IOException {
        return classify(connection, inspectableInterruptedReceipt(connection, database, journal, amountJournal,
            templateJournal, authorization, activePresent));
    }

    private static Receipt inspectableInterruptedReceipt(Connection connection, Path database, Path journal,
            Path amountJournal, Path templateJournal, String authorization, boolean activePresent)
            throws SQLException, IOException {
        Path target = receiptPath(journal);
        if (!activePresent && !Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Active drawer texture receipt still present");
        }
        DrawerTextureAdmission.requireSupported(connection, amountJournal, templateJournal);
        requireAuthorization(authorization);
        Receipt receipt = read(temporary(target));
        if (activePresent && !MessageDigest.isEqual(encode(receipt), encode(read(target)))) {
            throw new IOException("Active and temporary drawer receipts differ");
        }
        if (!receipt.database().equals(databaseIdentity(connection, database))
            || !receipt.authorization().equals(authorization)) {
            throw new IOException("Interrupted drawer receipt database or authorization differs");
        }
        return receipt;
    }

    private static Receipt inspectableReceipt(Connection connection, Path database, Path journal,
            Path amountJournal, Path templateJournal, String authorization) throws SQLException, IOException {
        Path target = receiptPath(journal);
        if (!Files.notExists(temporary(target), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved temporary drawer texture receipt");
        }
        DrawerTextureAdmission.requireSupported(connection, amountJournal, templateJournal);
        requireAuthorization(authorization);
        Receipt receipt = read(target);
        if (!receipt.database().equals(databaseIdentity(connection, database))
            || !receipt.authorization().equals(authorization)) {
            throw new IOException("Drawer texture receipt database or authorization differs");
        }
        return receipt;
    }

    private static DrawerTextureRowUpdate.ReceiptState classify(Connection connection, Receipt receipt)
        throws SQLException {
        var state = DrawerTextureRowUpdate.inspectInTransaction(connection, receipt.changes());
        if (state == DrawerTextureRowUpdate.ReceiptState.CONFLICT
            || !receipt.snapshot().equals(snapshot(connection, receipt.changes()))) {
            return DrawerTextureRowUpdate.ReceiptState.CONFLICT;
        }
        return state;
    }

    /**
     * Bind the actual compare-and-swap to the exact durable receipt and the
     * caller's independently authorized current batch. Never commit here.
     * A caller must abort the entire transaction on any exception and retain
     * the receipt. This is not an automatic recovery/replay entry point.
     */
    static void applyPreparedInTransaction(
        Connection connection, Path database, Path journal, Path amountJournal,
        Path templateJournal, String authorization, List<DrawerTextureRowUpdate.Change> authorized)
        throws SQLException, IOException {
        Path target = receiptPath(journal);
        var changes = checkedChanges(authorized);
        Receipt receipt = read(target);
        if (!receipt.changes().equals(changes)) throw new IOException("Authorized drawer batch differs from receipt");
        if (inspect(connection, database, target, amountJournal, templateJournal, authorization)
            != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE) {
            throw new SQLException("Drawer receipt does not own all exact before rows");
        }
        DrawerTextureRowUpdate.applyInTransaction(connection, changes);
        if (inspect(connection, database, target, amountJournal, templateJournal, authorization)
            != DrawerTextureRowUpdate.ReceiptState.ALL_AFTER) {
            throw new SQLException("Drawer texture write did not preserve its authorized database snapshot");
        }
    }

    private static List<DrawerTextureRowUpdate.Change> checkedChanges(
        List<DrawerTextureRowUpdate.Change> proposed) throws IOException {
        List<DrawerTextureRowUpdate.Change> changes = List.copyOf(proposed);
        if (changes.isEmpty() || changes.size() > MAX_ROWS) throw new IOException("Invalid drawer receipt row count");
        Set<String> ids = new HashSet<>();
        long length = 0;
        long foldedLength = 0;
        boolean folded = false;
        for (var change : changes) {
            if (!ids.add(change.id())) throw new IOException("Duplicate drawer receipt ID");
            String before = change.before();
            String after = change.after();
            if (before.length() > MAX_FIELD || after.length() > MAX_FIELD
                || !DrawerTextureReceiptPayload.historical(before)
                || !DrawerTextureReceiptPayload.canonical(after)) {
                throw new IOException("Invalid exact serialized drawer receipt payload");
            }
            folded |= !DrawerTextureReceiptPayload.canonical(before);
            length += (long) before.length() + after.length();
            foldedLength += ((before.length() + 2L) / 3) * 4 + after.length();
        }
        if ((folded ? foldedLength : length) > MAX_BYTES - 8192) {
            throw new IOException("Drawer receipt payload exceeds bound");
        }
        return changes;
    }

    private static void requireAuthorization(String value) throws IOException {
        if (value == null || !value.matches("[0-9a-f]{64}(?::[0-9a-f]{64})?")) {
            throw new IOException("Missing exact Doctor authorization fingerprint");
        }
    }

    private static Path receiptPath(Path journal) throws IOException {
        Path path = journal.toAbsolutePath().normalize();
        if (!FILE_NAME.equals(path.getFileName().toString()) || path.getParent() == null) {
            throw new IOException("Unexpected drawer texture receipt path");
        }
        requireOrdinaryAncestors(path.getParent());
        if (!Files.isDirectory(path.getParent(), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Missing ordinary drawer receipt directory");
        }
        return path;
    }

    private static void requireOrdinaryAncestors(Path path) throws IOException {
        for (Path cursor = path; cursor != null; cursor = cursor.getParent()) {
            if (Files.isSymbolicLink(cursor)) throw new IOException("Linked drawer texture path");
        }
        if (!path.toRealPath().equals(path)) throw new IOException("Ambiguous drawer texture path");
    }

    private static DatabaseIdentity databaseIdentity(Connection connection, Path database)
        throws SQLException, IOException {
        Path path = database.toAbsolutePath().normalize();
        requireOrdinaryAncestors(path);
        var binding = DrawerDatabasePath.capture(path);
        String actual = null;
        try (var statement = connection.createStatement(); var result = statement.executeQuery("PRAGMA database_list")) {
            while (result.next()) {
                if ("main".equals(result.getString("name"))) actual = result.getString("file");
            }
        }
        if (actual == null || actual.isBlank() || !Path.of(actual).toAbsolutePath().normalize().equals(path)) {
            throw new IOException("Drawer connection does not own the expected database");
        }
        return new DatabaseIdentity(path.toString(), binding.fileKey().toString());
    }

    /**
     * Stream every persisted owner, amount, counter and unrelated template.
     * Normalize only the exact authorized before/after rows to their before
     * representation. SQLite storage types participate in the digest.
     * Thus a commit changes neither the digest nor the approved identity set.
     */
    static String snapshot(Connection connection, List<DrawerTextureRowUpdate.Change> changes)
        throws SQLException {
        MessageDigest digest = digest();
        Map<String, DrawerTextureRowUpdate.Change> byId = new HashMap<>();
        for (var change : changes) byId.put(change.id(), change);
        Set<String> seen = new HashSet<>();
        put(digest, "ItemStack");
        try (var statement = connection.createStatement(); var result = statement.executeQuery(
            "SELECT ItemID, typeof(ItemID), hex(CAST(Item AS BLOB)), typeof(Item) FROM main.ItemStack ORDER BY ItemID COLLATE BINARY")) {
            while (result.next()) {
                put(digest, "row");
                String id = result.getString(1);
                String value = result.getString(3);
                var change = byId.get(id);
                if (change != null) {
                    String before = sqlHex(change.before());
                    String after = sqlHex(change.after());
                    if (!seen.add(id) || !("text".equals(result.getString(2)) && "text".equals(result.getString(4)))
                        || !(before.equals(value) || after.equals(value))) {
                        throw new SQLException("Drawer snapshot encountered changed authorized row");
                    }
                    value = before;
                }
                put(digest, id);
                put(digest, result.getString(2));
                put(digest, value);
                put(digest, result.getString(4));
            }
        }
        put(digest, "end");
        if (!seen.equals(byId.keySet())) throw new SQLException("Drawer snapshot missing authorized row");
        // Use type and hexadecimal byte representations, including for BLOBs,
        // rather than JDBC string coercion of non-template ledger columns.
        snapshotTable(connection, digest, "Container",
            List.of("ContainerID", "PlayerUUID", "SizeType", "IsPlaced", "LastLocation"));
        snapshotTable(connection, digest, "ItemStored", List.of("ContainerID", "ItemID", "Amount"));
        snapshotTable(connection, digest, "Environment", List.of("VarName", "VarValue"));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void snapshotTable(Connection connection, MessageDigest digest, String table,
                                      List<String> columns) throws SQLException {
        put(digest, table);
        List<String> fields = new ArrayList<>();
        for (String column : columns) {
            fields.add("typeof(" + column + ")");
            fields.add("hex(CAST(" + column + " AS BLOB))");
        }
        String select = String.join(",", fields);
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(
            "SELECT " + select + " FROM main." + table + " ORDER BY " + select)) {
            while (rows.next()) {
                put(digest, "row");
                for (int i = 1; i <= fields.size(); i += 2) {
                    String type = rows.getString(i);
                    // Preserve the original digest for every supported value.
                    // Reject REAL before hashing its lossy SQLite text representation.
                    if ("real".equals(type)) {
                        throw new SQLException("Drawer ledger contains a REAL value with ambiguous receipt bytes");
                    }
                    put(digest, type);
                    put(digest, rows.getString(i + 1));
                }
            }
        }
        put(digest, "end");
    }

    private static String sqlHex(String value) {
        return HexFormat.of().withUpperCase().formatHex(value.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(MessageDigest digest, String value) {
        if (value == null) {
            digest.update(ByteBuffer.allocate(4).putInt(-1).array());
            return;
        }
        byte[] raw = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(4).putInt(raw.length).array());
        digest.update(raw);
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static String sha(byte[] raw) {
        return HexFormat.of().formatHex(digest().digest(raw));
    }

    private static String encoded(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decoded(String value) throws IOException {
        return decoded(value, MAX_FIELD);
    }

    private static String decoded(String value, int maximumEncodedLength) throws IOException {
        if (value.length() > maximumEncodedLength || !DrawerTextureReceiptPayload.canonical(value)) {
            throw new IOException("Invalid receipt encoded field");
        }
        String decoded = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
        if (!encoded(decoded).equals(value)) throw new IOException("Invalid receipt field encoding");
        return decoded;
    }

    private static byte[] encode(Receipt receipt) throws IOException {
        // Keep canonical v1 receipts byte-identical. Folded historical before text needs
        // an outer encoding so line separators never become receipt record delimiters.
        boolean folded = receipt.changes().stream()
            .anyMatch(row -> !DrawerTextureReceiptPayload.canonical(row.before()));
        StringBuilder body = new StringBuilder(folded ? FOLDED_HEADER : HEADER).append('\n')
            .append(encoded(receipt.database().path())).append('\n')
            .append(encoded(receipt.database().fileKey())).append('\n')
            .append(receipt.authorization()).append('\n').append(receipt.snapshot()).append('\n');
        for (var row : receipt.changes()) {
            body.append(row.id()).append('\t').append(folded ? encoded(row.before()) : row.before())
                .append('\t').append(row.after()).append('\n');
        }
        String payload = body.toString();
        byte[] result = (payload + sha(payload.getBytes(StandardCharsets.UTF_8)) + "\n")
            .getBytes(StandardCharsets.UTF_8);
        if (result.length > MAX_BYTES) throw new IOException("Drawer texture receipt exceeds bound");
        return result;
    }

    /**
     * Verify the complete canonical receipt and its exact current Doctor
     * authorization before a maintenance worker opens any SQLite connection.
     * A filename, archive digest or marker alone never supplies grant authority.
     * This is a read-only bounded payload check; SQL and persistent identity are
     * independently reverified by the recovery layer before retiring a marker.
     */
    static String verifiedMarkerDigest(Path marker, String authorization) throws IOException {
        requireAuthorization(authorization);
        Receipt receipt = read(marker);
        if (!authorization.equals(receipt.authorization())) {
            throw new IOException("Interrupted drawer marker belongs to another Doctor authorization");
        }
        return sha(encode(receipt));
    }

    private static Receipt read(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_BYTES) {
            throw new IOException("Missing or oversized ordinary drawer texture receipt");
        }
        byte[] raw;
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            raw = stream.readNBytes(MAX_BYTES + 1);
        }
        return decode(raw);
    }

    private static Receipt decode(byte[] raw) throws IOException {
        if (raw == null || raw.length == 0 || raw.length > MAX_BYTES) {
            throw new IOException("Drawer texture receipt exceeds bound");
        }
        String[] lines = new String(raw, StandardCharsets.UTF_8).split("\n", MAX_ROWS + 8);
        boolean folded = FOLDED_HEADER.equals(lines[0]);
        if (lines.length < 8 || lines.length > MAX_ROWS + 7 || !(folded || HEADER.equals(lines[0]))
            || !lines[lines.length - 1].isEmpty() || !lines[4].matches("[0-9a-f]{64}")) {
            throw new IOException("Invalid drawer texture receipt format");
        }
        requireAuthorization(lines[3]);
        List<DrawerTextureRowUpdate.Change> changes = new ArrayList<>();
        try {
            for (int i = 5; i < lines.length - 2; i++) {
                String[] fields = lines[i].split("\t", 4);
                if (fields.length != 3) throw new IOException("Invalid drawer texture receipt row");
                changes.add(new DrawerTextureRowUpdate.Change(fields[0],
                    folded ? decoded(fields[1], MAX_ENCODED_FIELD) : fields[1], fields[2]));
            }
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid drawer texture receipt identity", invalid);
        }
        Receipt receipt = new Receipt(new DatabaseIdentity(decoded(lines[1]), decoded(lines[2])),
            lines[3], lines[4], checkedChanges(changes));
        if (!MessageDigest.isEqual(raw, encode(receipt))) throw new IOException("Drawer texture receipt checksum differs");
        return receipt;
    }

    /** Require exact original main file even for an empty SQL-owned pass. */
    static String requireSqlDatabase(Connection connection, Path database) throws IOException, SQLException {
        return identityDigest(databaseIdentity(connection, database));
    }

    private static String identityDigest(DatabaseIdentity identity) {
        MessageDigest hash = digest();
        put(hash, identity.path());
        put(hash, identity.fileKey());
        return HexFormat.of().formatHex(hash.digest());
    }

    /** Check archived bytes against their original identity, independent of later gameplay. */
    static SqlEvidence archivedEvidence(String identity, String authorization, byte[] bytes) throws IOException {
        Receipt receipt = decode(bytes);
        if (!receipt.authorization().equals(authorization)
                || !identityDigest(receipt.database()).equals(identity)) {
            throw new IOException("Archived SQL drawer receipt belongs to another database or grant");
        }
        return new SqlEvidence(receipt.snapshot(), receipt.changes());
    }

    /** Canonical v1/v2 SQL receipt bytes. No mutation or filesystem publication. */
    static byte[] sqlPayload(Connection connection, Path database, String authorization,
            List<DrawerTextureRowUpdate.Change> proposed) throws IOException, SQLException {
        requireAuthorization(authorization);
        var changes = checkedChanges(proposed);
        if (DrawerTextureRowUpdate.inspectInTransaction(connection, changes, true)
                != DrawerTextureRowUpdate.ReceiptState.ALL_BEFORE) {
            throw new SQLException("SQL drawer receipt requires exact before rows");
        }
        return encode(new Receipt(databaseIdentity(connection, database), authorization,
            snapshot(connection, changes), changes));
    }

    record SqlEvidence(String beforeLedger, List<DrawerTextureRowUpdate.Change> changes) {
        SqlEvidence {
            changes = List.copyOf(changes);
        }
    }

    /** Shared codec and exact original database/grant binding. */
    static SqlEvidence sqlEvidence(Connection connection, Path database, String authorization, byte[] bytes)
            throws IOException, SQLException {
        requireAuthorization(authorization);
        Receipt receipt = decode(bytes);
        if (!receipt.authorization().equals(authorization)
                || !receipt.database().equals(databaseIdentity(connection, database))) {
            throw new IOException("SQL drawer receipt belongs to another database or grant");
        }
        return new SqlEvidence(receipt.snapshot(), receipt.changes());
    }

    private static Path temporary(Path target) {
        return target.resolveSibling(target.getFileName() + ".tmp");
    }

    private static void requireAbsent(Path target) throws IOException {
        if (!Files.notExists(target, LinkOption.NOFOLLOW_LINKS)
            || !Files.notExists(temporary(target), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unresolved drawer texture receipt");
        }
    }

}
