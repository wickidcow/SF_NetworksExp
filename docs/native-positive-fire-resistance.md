# Networks #122: positive nondefault fire-resistance proof

The existing native fire fixture deliberately observes a `NETHERITE_SWORD` after setting `IS_FIRE`. It permits an absent ItemMeta resistance override and must remain an observation, not positive persistence evidence. Paper's `CraftItemMetas` constructs ItemMeta from the component patch; `CraftItemStack.resetData` documents that a value equal to the item's default clears that patch. This makes a material with default fire resistance unsuitable as the only positive override fixture. The new check keeps that observation and every previous negative/map/storage control.

## Native acceptance

The existing two-process Quantum lane now also uses a synthetic `DIAMOND_SWORD`, amount **1**, with explicit `IS_FIRE`, a STRING owner sentinel, LONG ledger and BYTE_ARRAY payload. Its freshly created metadata must start without a resistance override. The real server must retain positive `IS_FIRE` after `setItemMeta`, clone, Bukkit binary serialization/deserialization and the second clean JVM. Each boundary requires exact material, amount, typed values, native serialized bytes, symmetric `isSimilar`, and the unchanged production `ItemDifferenter` predicate and diagnostic.

Absent and explicit `IS_EXPLOSION` controls use the same diamond material and identical sentinel values, so comparison must reach `neq.fireresistant` in both directions. They cannot pass through an earlier type/PDC mismatch. Diagnosis must preserve the original and control bytes.

The seed process exclusively creates `native-nondefault-fire-resistance-item.bin`. The second process must load those exact bytes, retain the positive state and leave the original file unchanged. The Python runner separately snapshots the seed file before restart, rejects missing/duplicate/wrong positive markers, and compares the file afterward. Both runners retain the raw fixture, source hash in `inputs.json`, console logs and `native-fire-evidence.json`. Parser rejection tests do not substitute for actual server execution.

## Scope

Required native lanes remain Purpur **1.21.11/2568** and Paper **26.3/176, 194**, each with its original pinned server, exact tested core and same-run addon. No marker or result is accepted from an older commit. A passing run establishes runtime-local positive nondefault metadata preservation for this synthetic fixture, not cross-version historical fire-tag rollback, map-tint recovery, authentic AlbionMC items, all damage-type sets, Folia ownership or a replacement API strategy. Issue #122 stays open; the six deprecated production calls, Java 21 universal target, plugin version and published assets remain unchanged.

Source references inspected for the fixture design:

- [Paper 1.21.11 CraftItemMetas](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/src/main/java/org/bukkit/craftbukkit/inventory/CraftItemMetas.java): ItemMeta is read from `getComponentsPatch()`.
- [Paper 1.21.11 CraftItemStack](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/src/main/java/org/bukkit/craftbukkit/inventory/CraftItemStack.java): resetting to a material default clears the component patch.
