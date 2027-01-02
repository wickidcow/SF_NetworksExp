<div align="center">

# 🌐📦 Networks — Slimefun Legacy

**Storage networks, remote access, automation, crafting, and high-capacity item movement for Slimefun.**

[![Visual Wiki](https://img.shields.io/badge/Visual%20Wiki-Open%20Documentation-6bd425?style=for-the-badge&logo=github)](https://wickidcow.github.io/SF_NetworksExp/)

![Slimefun Legacy](https://img.shields.io/badge/Slimefun-Legacy-6bd425?style=for-the-badge)
![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)
![Maintained for AlbionMC.com](https://img.shields.io/badge/Maintained%20for-albionmc.com-7b68ee?style=for-the-badge)

</div>

> [!IMPORTANT]
> Networks Legacy is an **unofficial community-maintained continuation** with Slimefun Legacy as its primary target. It is developed and maintained for use on **albionmc.com**, while preserving the Networks/NetworksExpansion project history and saved-world identity.

## 🌐 What does Networks do?

Networks creates a powerful Slimefun **digital storage and logistics system**. Players can connect storage, move items through network nodes, access inventories through Grids, use Drawers and Quantum Storage, import/export items, automate crafting, and build larger Cargo-style logistics systems.

The maintained fork preserves the Bukkit plugin name `Networks`, existing Slimefun item IDs, persistent-data namespaces, placed machines, and established storage/database locations wherever practical so existing worlds can upgrade without an intentional format reset.

## 📦 Classic storage routing

This fork preserves the original Networks storage model. A Network Cell is normal loose network storage, not a forced
overflow-only tier. An assigned Quantum Storage participates in direct Grid deposit/withdrawal when a Network Monitor
exposes it to the network. The standard Network Monitor now auto-detects supported storage touching any of its six
sides, with no direction setting in its GUI; the dedicated input-only/output-only monitor variants remain directional.

A Network Pusher is a separate active transfer path: it withdraws its configured item from the network and inserts it
into the adjacent Slimefun machine or storage. This means an item inserted through a Grid can legitimately appear in a
Cell first and then be moved into an assigned Quantum Storage by a Pusher. Empty Quantum Storage never auto-assigns an
item type; the stored item must be assigned explicitly.

For classic behavior, withdrawal follows the original loose-storage order: **Cells → crafter outputs → Greedy storage
→ exposed deep storage**. That prevents a Pusher aimed at an exposed Quantum Storage from preferentially withdrawing
the same item from that Quantum Storage instead of draining the Cell inventory it is intended to move.

## 🛡️ Slimefun Legacy maintenance

Slimefun Legacy is the primary release target. [Gugu Slimefun](https://github.com/SlimefunGuguProject/Slimefun4) is the only external core tested by GitHub Actions. Packaging uses the verified Legacy core after both builds pass.

### Stability and storage safeguards

- preservation of hundreds of existing item IDs, recipes, namespaces, and placed blocks;
- transfer rollback and post-deposit compensation diagnostics;
- transactional drawer amount snapshots;
- startup database backups and SQLite integrity checks;
- recovery journaling for critical storage operations;
- controller circuit breakers and bounded Doctor maintenance;
- chunk-lifecycle cleanup and safer node registration;
- optional Infinity Expansion 2 storage-unit integration through a fail-soft adapter;
- `/networks doctor` diagnostics for databases, transfers, controllers, registries, and storage adapters.

Back up the complete server before replacing an established Networks build. Test Controllers, Grids, Drawers, storage units, Importers/Exporters, Pushers/Grabbers, wireless links, blueprints, autocrafters, chunk unload/reload, and a clean restart before moving a new build into production.

Do **not** use `/reload` when changing Slimefun or Networks JARs.

### Read InfinityExpansion2 storage counts

Both grid styles show the reserve plus matching items already in the output slot. Pending input is excluded. With the ten-tier Legacy build of IE2, a tier 10 unit holding 137,438,953,408 in reserve and 64 in output shows **137,438,953,472**. The capacity limits the reserve, so a full reserve can have additional items in output. Switching Monitors abbreviate network totals only when the label remains exact.

### Inspect storage items while the server is running

Run `/networks doctor items` from the console or with `networks.commands.doctor` or `networks.admin`. The manual `/networks doctor scan` also starts this check after its integrity report. Wait for the storage summary. The separate Slimefun inventory scan does not include these private templates.

- **Quantum physical outputs** report slot 7 separately even for a zero reserve. The display icon contains no additional stock. Unavailable menus are skipped. A full output can remain after the reserve reaches zero.
- **Quantum caches** cover loaded, nonempty caches. Samples show the world, coordinates, quantity and Slimefun ID. Empty, unloaded or retired cache entries count as skipped. The scan never loads chunks or opens portable quantum items.
- **Drawer templates** cover the in-memory catalog, including templates shared by placed and portable drawers. A template number identifies one catalog entry, which can have multiple owners or no remaining stock. It is not a container balance. An unavailable catalog means coverage is incomplete.
- **IE2 stored templates** cover loaded InfinityExpansion2 Storage Units in tiers 1–6 and any registered tiers 7–10. Older six-tier builds remain supported. **IE2 physical buffers** show the input and output slots separately. Each sample lists the block, source and quantity. The summary counts templates and stacks. It never adds buffer counts to the cache balance.
- **IE2 holds** skip the entire unit, including both buffers, if IE2 reports a transfer in progress, an unresolved balance or missing safety checks. Wait for transfers to finish and scan again. If the hold persists, inspect the owning addon before moving items. Missing tiers, changed cache catalogs and unreadable storage can leave coverage incomplete. Doctor never loads offline chunks or writes to IE2 storage.
- **Protected aliases** show the saved ID and the current ID when both resolve to the same live definition. For example, IE2 can register `END_ESSENCE` as an alias for `IE_ENDER_ESSENCE`. The ID alone cannot establish that two items have equivalent metadata. The scan never substitutes the current item for an alias.
- **Presentation** means only name, lore or custom model data differs from the registered item after comparing at the stored stack size. **Other** includes private metadata, material changes and customized items. **Unknown** means the ID is invalid or unavailable. **Untagged** includes vanilla items. Failures need separate investigation.

Samples show up to six distinct item IDs per group. This is a rolling read-only check of live caches, so transfers may change the results during a scan. It never authorizes replacement or changes quantities. Leave custom or owner-bound items intact. Quantum model repairs require a separate console preview and confirmation. For eligible drawer updates, use the backed-up maintenance procedure below.

### Update one loaded quantum storage model

Back up the world and Slimefun data first. Pause transfers to this machine, close its menu and clear its input. The server can stay online. Use the **local server console**.

1. Run `networks doctor items` and find a quantum cache with a presentation difference.
2. Run `networks doctor quantum <world> <x> <y> <z>` using its block coordinates. For example, `networks doctor quantum world 167 100 160`. Use a loaded world with a single-word name. If the display is stale, open and close the machine after transfers stop and preview again.
3. Review the item ID, location, model change and stored count. To apply that one change, run the printed `networks doctor quantum confirm <token>` within 60 seconds. Any new preview or confirmation invalidates the preceding token.
4. Check the machine and run the scan again. Confirmation verifies the live cache and menu slot. Check the saved result after a normal restart before rolling out more changes.

Model previews leave physical buffers untouched. A proposed reserve change that would strand a currently stackable output is refused. With the matching Legacy preflight, Doctor also refuses unsettled display metadata before publishing the reserve. Earlier core builds provide the final save check only. Keep transfers paused and review the saved ledger if a check fails. Never replace or top up an output to force approval.

An absent or zero model can become a single positive numeric model. For existing positive models, the exact item ID, previous number and target must match the checksum-pinned Slimefun Legacy v84 alias table. Other cores and changed tables cannot authorize positive replacements. The projected item must exactly match both its registered template and its recipe output. Differences in private data, names, lore, other model fields or material block the update. The command leaves the existing output stack alone, so items already withdrawn can still have the old model. A stock, output, template or owner change can invalidate the preview. Portable quantum stores and unloaded blocks are excluded.

If the server reports uncertain state, stop transfers and inspect the machine and logs. Preserve backups and avoid retrying until the cache, display and stock agree.

### Restore stacking after the older Quantum lore conversion

Use the matching Legacy core with verified lore repair support. This opt-in operation is limited to placed stores with a verified historical formatting difference. It does not run during ticking, transfers, normal scans or bulk model updates. Translation remains display only.

From the console, use `networks doctor scan` or `sf doctor scan` to locate differences.
General repairs leave private inventory changes for separate approval.
On an empty test server with transfers paused and a complete backup, use
`networks doctor repair quantum bulk-lore [world]` or
`sf doctor update quantum bulk-lore [world]` to preview up to 16 loaded stores.
Keep each original output in place. Review every location, item ID and count before using
the printed one-use confirmation within 60 seconds. Each store gets a separate database read
and verified save. Skips are counted by reason. If a save is uncertain, keep the server closed
and investigate before retrying. Restart and verify stock and stacking before reopening.
Ordinary `bulk` still checks models only. For a single location follow the steps below.

1. Pause automation, keep players offline and back up the stopped server, including the world and databases. Test a restored copy first. Record the reserve and buffered output separately.
2. Leave the original output untouched. With the machine loaded, input empty and no viewers, use the local console to run `sf doctor update quantum lore <world> <x> <y> <z>` or `networks doctor quantum lore <world> <x> <y> <z>`.
3. Check the previewed location, ID, reserve and output. Confirm the single-use token within 60 seconds using `sf doctor update quantum confirm <token>`. Wait for save readback. Restart normally and verify both counts and stacking before resuming transfers.

The existing template must match the current registered item, recipe and actual output in every respect after copying only the lore. Legacy also checks the old display against the exact historical conversion. Unrecognized, customized or missing evidence stays protected. Never insert new stock to create evidence. On an uncertain save, leave access paused, keep backups and investigate on a copy. Do not replay the token or add replacement items.

### Preview a batch of loaded quantum stores

Use the same backup and idle-machine precautions as for one store. At the local console run `networks doctor quantum bulk world` for a loaded world named `world`, or `networks doctor quantum bulk` for all loaded worlds. The preview inspects up to four caches per tick. Review every listed location, item ID, count and model change. If any proposal is unexpected, let the token expire.

A preview retains at most 16 eligible machines and 4 MiB of item snapshots. Use the printed `networks doctor quantum confirm <token>` within 60 seconds. Confirmation rechecks one listed machine per tick. Changes to the cache, stock, output, template or ownership invalidate that entry. An uncertain write stops the batch. Earlier verified changes remain applied. Check the summary and scan again for remaining machines. Over-budget entries may need an individual preview.

### 🧰 Update old drawer items

Use this separate pass for **private drawer templates** in an existing `plugins/Networks/CargoStorageUnits.db`. It requires paired Slimefun Legacy and Networks builds with item-update support. Ordinary `sf doctor update auto` skips this database.

1. **Stop the server and back up the whole server.** Keep players out until maintenance and the next restart finish.
2. In `plugins/Networks/config.yml`, set `database.doctor-maintenance-only` to `true` under `database`. Start the server. Normal Networks gameplay stays off.
3. At the **local server console**, run `sf doctor update networks`. Check progress with `sf doctor update status`.
4. Wait for **Networks private drawer item update Doctor verified**. The count is changed templates. `NOT_TARGET` counts excluded templates left untouched. Stop the server, set the option back to `false`, restart normally and check drawer counts and withdrawals before reopening.

**Interrupted?** Keep the same plugin JARs, settings, recovery folder, database files and receipts. Restart in maintenance mode and run `sf doctor update networks resume` at the local console. If verification fails, keep the server closed and preserve the logs and backups. Never delete a checkpoint or start a different pass to clear it.

This pass updates eligible names, lore and the first custom-model number. It preserves stock amounts and private data. Ambiguous drawer matches block the pass. QuickShop stock, portable Quantum Storage and other plugins’ private inventories are outside this command.

## ❤️ Credits & project lineage

Networks Legacy stands on work from several branches of the Networks family:

- **Sefiraat** — creator of the original **Networks** project and its classic English gameplay/wording.
- **Sefiraat/Networks** — original source repository and root of this fork chain.
- **SlimefunGuguProject contributors** — later Slimefun compatibility and maintenance work used throughout the wider Networks family.
- **ytdd9527/NetworksExpansion** — the **immediate upstream fork** from which `wickidcow/SF_NetworksExp` was created.
- **ytdd9527, balugaq, yitoudaidai, tinalness, and other NetworksExpansion contributors** — important later development and maintenance.
- **Other Networks/NetworksExpansion community forks** — additional fixes and compatibility ideas reviewed during maintenance.
- **wickidcow / Slimefun Legacy** — current preservation, storage-safety, and compatibility maintenance for modern servers and albionmc.com.

This fork intentionally preserves those credits and does not claim ownership of the original Networks design or community work.

## 📜 GNU General Public License v3.0

Networks Legacy is licensed under the **GNU General Public License v3.0 (GPLv3)**. See `LICENSE` for the complete terms.

If you distribute Networks or a modified GPL-covered version, comply with GPLv3, including preserving applicable notices, identifying modified versions, licensing covered modified source under GPLv3, and making the required Corresponding Source available when distributing object code.

The software is supplied **without warranty** as described by GPLv3.

## ⚖️ Independence & trademark notice

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

Networks, Slimefun Legacy, and this maintenance fork are independent community projects. They are not sponsored, endorsed, approved, or operated by Mojang Studios or Microsoft. Minecraft-related names, brands, and assets remain the property of their respective rights holders.

This fork is also not represented as an official release of Sefiraat, the SlimefunGuguProject, ytdd9527, NetworksExpansion contributors, or the original Slimefun team unless explicitly stated by those parties.

---

<div align="center">

**🌐 Connect it. Store it. Craft it. Move it. 📦**

</div>
