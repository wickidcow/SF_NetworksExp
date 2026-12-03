# Metadata API compatibility

Networks keeps one Java 21 plugin with a Paper 1.21.11 runtime floor. The
metadata API differs between that floor and Paper 26.3; the universal JAR
must preserve older item identity without linking a newer-only method.

## Damage resistance

`ItemMetadataCompatibility` resolves the public
`ItemMeta.getDamageResistantTypes()` reader once when available. Its return
value must be a **named** registry tag whose `TagKey` is `IS_FIRE`. An explicit
set containing exactly the fire members remains a direct set and is not
reclassified as the historical named tag. Other tags, mixed direct sets and
absent metadata retain their previous classification.

Paper 1.21.11 does not expose the new reader. Only absence of that method
selects the retained public legacy tag accessor and its original
`Objects.equals(value, DamageTypeTags.IS_FIRE)` comparison. An unexpected
return type or failed invocation does not select a fallback, invent missing
metadata, or authorize item equality. Runtime exceptions and errors remain
visible to the caller.

The public API lookup is necessary for the supported version boundary. No
CraftBukkit/NMS implementation access, classloader injection, broad warning
suppression, PDC rewrite or serialized-item migration is involved.

## Map colors

Paper 1.21.11 has functional per-item map tints. Those public readers and the
writer remain in use through the compatibility bridge. The comparison
preserves the original order: view presence, tint presence, different view,
then tint value. `MapUtil.apply` still applies green to new image maps where
the runtime implements map colors.

The modern API defines three no-op defaults: `hasColor()` is false,
`getColor()` is null, and `setColor()` does nothing. The bridge skips those
obsolete operations only when the concrete metadata implementation inherits
**all three** defaults directly from `MapMeta`. A server/fork override is
still dispatched through its public methods. Neither a version string nor a
failed reflective read is treated as proof that historical tint is absent.

There is no new blanket equality rule. Distinct map views remain distinct,
and older red, green and untinted items keep their original identity on the
runtime that supports their color. This bridge does not make Minecraft's
removed map-color component reappear when a newer server imports an item.

## Verification contract

Both the ordinary 1.21.11 build and the separate Paper 26.3 source compile use
`-Xlint:deprecation`, `-Xlint:removal` and `-Werror`. The retained compiler
report now requires a fresh successful `compileJava` and zero production
diagnostics; an empty log or cached task is not a successful compile receipt.

The baseline map and damage-resistance unit regressions remain enabled.
Additional tests exercise a modern public API shape, the direct/named
distinction, unknown method shapes, undefined reads and error propagation.

`MetadataCompatibilityProbe` runs in the existing disposable native Quantum
Storage restart lanes. On the exact input JAR it:

- Invokes the real map writer and actual renderer callback, checking map
  association, scale, lock, scaling and the functional baseline green tint.
- Compares the rendered 128×128 ARGB bytes with an independent decode of the
  unchanged terminal PNG: SHA256
  `fa077274c1363a539604a3df6b4818185f40ff8f141aeda32ad9c1d164d5774d`.
- Persists red, green and untinted native filled maps with amount seven and
  the same exact STRING owner, LONG ledger and BYTE_ARRAY payload. Baseline
  tints must remain different after native cloning, binary serialization and
  a separate JVM restart.
- Compares each pair through the production reader and the original public
  API comparator. Different physical map views must remain distinct.
- Verifies exact saved bytes, all three PDC keys/types/values, counts and
  renderer output after restarting the same disposable world.

The Python runner independently requires the complete native marker, all
five fixture files, exact renderer pixel digest and unchanged bytes across
the two phases. Rejection tests cover skipped/duplicate receipts, missing
fixtures, changed saved items, pixel corruption and an absent seed.

Existing positive fire, five native damage-keyset cases, old-runtime forward
import, Quantum storage, manager, historical-name and optional-core lanes
remain mandatory. A native fixture is not a real player's historical world,
a connected-client screenshot or permission to downgrade a world saved by a
newer Minecraft version. The unchanged original input fixture and backup
must remain available for any separate historical-world rollback acceptance.

## API references

- [Paper 1.21.11 ItemMeta](https://jd.papermc.io/paper/1.21.11/org/bukkit/inventory/meta/ItemMeta.html)
- [Paper 26.3 ItemMeta](https://jd.papermc.io/paper/26.3/org/bukkit/inventory/meta/ItemMeta.html)
- [Paper 1.21.11 MapMeta](https://jd.papermc.io/paper/1.21.11/org/bukkit/inventory/meta/MapMeta.html)
- [Paper 26.3 MapMeta](https://jd.papermc.io/paper/26.3/org/bukkit/inventory/meta/MapMeta.html)
- [Issue #122](https://github.com/wickidcow/SF_NetworksExp/issues/122)
