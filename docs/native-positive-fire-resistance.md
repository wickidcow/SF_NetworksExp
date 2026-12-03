# Networks #122: positive nondefault fire-resistance proof

The existing native fire fixture deliberately observes a `NETHERITE_SWORD` after setting `IS_FIRE`. It permits an absent ItemMeta resistance override and must remain an observation, not positive persistence evidence. Paper's `CraftItemMetas` constructs ItemMeta from the component patch; `CraftItemStack.resetData` documents that a value equal to the item's default clears that patch. This makes a material with default fire resistance unsuitable as the only positive override fixture. The new check keeps that observation and every previous negative/map/storage control.

## Native acceptance

The existing two-process Quantum lane now also uses a synthetic `DIAMOND_SWORD`, amount **1**, with explicit `IS_FIRE`, a STRING owner sentinel, LONG ledger and BYTE_ARRAY payload. Its freshly created metadata must start without a resistance override. The real server must retain positive `IS_FIRE` after `setItemMeta`, clone, Bukkit binary serialization/deserialization and the second clean JVM. Each boundary requires exact material, amount, typed values, native serialized bytes, symmetric `isSimilar`, and the unchanged production `ItemDifferenter` predicate and diagnostic.

Absent and explicit `IS_EXPLOSION` controls use the same diamond material and identical sentinel values, so comparison must reach `neq.fireresistant` in both directions. They cannot pass through an earlier type/PDC mismatch. Diagnosis must preserve the original and control bytes.

The seed process exclusively creates `native-nondefault-fire-resistance-item.bin`. The second process must load those exact bytes, retain the positive state and leave the original file unchanged. The Python runner separately snapshots the seed file before restart, rejects missing/duplicate/wrong positive markers, and compares the file afterward. Both runners retain the raw fixture, source hash in `inputs.json`, console logs and `native-fire-evidence.json`. Parser rejection tests do not substitute for actual server execution.

## Forward import and native damage keysets

Both Paper 26.3 lanes also require the positive binary produced by the **same run's** Purpur 1.21.11 lane. Before starting the destination JVM, the runner binds that input to the upstream successful positive receipt, distinct process IDs, exact fixture hash/size, and matching tested core, addon and probe hashes. Both the original downloaded file and the staged copy must remain unchanged. A different DataVersion may legitimately produce different destination bytes; the seed process saves that destination representation once, and the second JVM must preserve it exactly. Positive metadata, typed PDC, amount, clone/binary identity and symmetric absent/explosion comparator controls are required after import and restart. `native-fire-forward-evidence.json` records source and destination hashes separately.

`DamageKeysetProbe26_3.java` is compiled only against the two pinned 26.3 native APIs. The shared Java 21-compatible test probe invokes it only on 26.3 through mandatory test-only reflection; missing classes, signatures or failures fail the lane. It creates five same-material, amount-seven fixtures with identical typed PDC: named `IS_FIRE`, a direct list of exactly those members, direct `EXPLOSION`, direct fire members plus `EXPLOSION`, and absent resistance. Each retains exact member keys **and** named/direct shape through metadata copy, clone, binary serialization and a second JVM. Every different representation must remain natively nonsimilar. The production diagnostic must stay symmetric and identify a fire mismatch exactly when one side is named `IS_FIRE`; no production API is replaced. Direct-set classification is not a claim about actual dropped-item damage immunity.

The 26.3 helper additionally verifies the imported 1.21.11 item is still a modern named fire tag with the exact native members. An independent Python oracle requires every case and the imported-item marker, verifies the fire/equivalent/mixed/nonfire membership relationships, and snapshots every binary and key manifest across restart. Native artifacts retain the original input, imported binary, all five keyset binaries, key manifest and receipts. Parser tests reject missing, duplicate, misclassified, wrong-source or rewritten evidence.

Exact pinned Paper source confirms why representation must be explicit: deprecated `getDamageResistant()` returns a legacy tag only for a named native holder set, and returns null for direct sets, including a direct set with exactly the fire-tag members. Converting this to a contains-fire-member test would change the historical Networks predicate. Builds 176 and 194 use identical relevant API/implementation blobs:

- [Build 176 ItemMeta API](https://github.com/PaperMC/Paper/blob/abe55c52423d3bacc32fdbbe10184ffdf8d6af9e/paper-api/src/main/java/org/bukkit/inventory/meta/ItemMeta.java)
- [Build 176 CraftMetaItem](https://github.com/PaperMC/Paper/blob/abe55c52423d3bacc32fdbbe10184ffdf8d6af9e/paper-server/src/main/java/org/bukkit/craftbukkit/inventory/CraftMetaItem.java)
- [Build 194 PaperRegistrySets](https://github.com/PaperMC/Paper/blob/39887673fbf5a8a9de81050359f5f86771d617d8/paper-server/src/main/java/io/papermc/paper/registry/set/PaperRegistrySets.java)

## Scope

Required native lanes remain Purpur **1.21.11/2568** and Paper **26.3/176, 194**, each with its original pinned server, exact tested core and same-run addon. No marker or result is accepted from an older commit. A passing run establishes runtime-local positive preservation, synthetic forward import and the five explicit native keyset cases. It does not establish downgrade/historical-world rollback, map-tint recovery, authentic AlbionMC items, all damage-type sets, Folia ownership or a replacement API strategy. Issue #122 stays open; the six deprecated production calls, Java 21 universal target, plugin version and published assets remain unchanged.

Source references inspected for the fixture design:

- [Paper 1.21.11 CraftItemMetas](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/src/main/java/org/bukkit/craftbukkit/inventory/CraftItemMetas.java): ItemMeta is read from `getComponentsPatch()`.
- [Paper 1.21.11 CraftItemStack](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/src/main/java/org/bukkit/craftbukkit/inventory/CraftItemStack.java): resetting to a material default clears the component patch.
