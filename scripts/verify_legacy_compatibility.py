#!/usr/bin/env python3
from __future__ import annotations

from collections import Counter
from pathlib import Path
import re
import sys
import yaml

ROOT = Path(__file__).resolve().parents[1]
CJK = re.compile(r"[\u3400-\u9fff]")
TOKEN = re.compile(r"%\d*\$?[a-zA-Z]|%s|\{\d+\}")
ERRORS: list[str] = []


def require(condition: bool, message: str) -> None:
    if not condition:
        ERRORS.append(message)


def read(path: str) -> str:
    file = ROOT / path
    require(file.is_file(), f"missing required file: {path}")
    return file.read_text(encoding="utf-8") if file.is_file() else ""


def token_counter(node) -> Counter:
    counter = Counter()
    if isinstance(node, dict):
        for value in node.values():
            counter.update(token_counter(value))
    elif isinstance(node, list):
        for value in node:
            counter.update(token_counter(value))
    elif isinstance(node, str):
        counter.update(TOKEN.findall(node))
    return counter


def verify_locale_structure(source, translated, path=()):
    label = ".".join(map(str, path)) or "<root>"
    if isinstance(source, dict):
        if not isinstance(translated, dict):
            ERRORS.append(f"English locale type mismatch at {label}")
            return
        for key, value in source.items():
            if key not in translated:
                ERRORS.append(f"missing English locale path: {label}.{key}")
                continue
            verify_locale_structure(value, translated[key], path + (key,))
    elif isinstance(source, list):
        if not isinstance(translated, list) or not translated:
            ERRORS.append(f"English locale list missing at {label}")
            return
        if token_counter(source) != token_counter(translated):
            ERRORS.append(f"placeholder mismatch in list at {label}")
    elif isinstance(source, str):
        if not isinstance(translated, str):
            ERRORS.append(f"English locale string missing at {label}")
        elif Counter(TOKEN.findall(source)) != Counter(TOKEN.findall(translated)):
            ERRORS.append(f"placeholder mismatch at {label}")


build = read("build.gradle.kts")
plugin = yaml.safe_load(read("src/main/resources/plugin.yml")) or {}
config = yaml.safe_load(read("src/main/resources/config.yml")) or {}
locale_text = read("src/main/resources/lang/en-US.yml")
locale = yaml.safe_load(locale_text) or {}
source_locale = yaml.safe_load(read("scripts/localization/zh-CN-source.yml")) or {}
baseline_ids = [line for line in read("compatibility/item-ids-2.1.111.txt").splitlines() if line]
build_workflow = read(".github/workflows/build.yml")
compatibility_workflow = read(".github/workflows/compatibility.yml")
workflow = build_workflow + "\n" + compatibility_workflow
changelog = read("CHANGELOG.md")
simple_recipe_choice = read("src/main/java/com/balugaq/netex/api/data/SimpleRecipeChoice.java")
wrapper = read("gradle/wrapper/gradle-wrapper.properties")
networks_java = read("src/main/java/io/github/sefiraat/networks/Networks.java")
config_manager = read("src/main/java/com/ytdd9527/networksexpansion/core/managers/ConfigManager.java")
network_storage = read("src/main/java/io/github/sefiraat/networks/NetworkStorage.java")
query_queue = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/QueryQueue.java")
data_source = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DataSource.java")
blueprint_type = read("src/main/java/io/github/sefiraat/networks/utils/datatypes/PersistentCraftingBlueprintType.java")
stack_utils = read("src/main/java/io/github/sefiraat/networks/utils/StackUtils.java")
storage_unit = read("src/main/java/com/balugaq/netex/api/data/StorageUnitData.java")
inventory_util = read("src/main/java/com/balugaq/netex/utils/InventoryUtil.java")
block_menu_util = read("src/main/java/com/balugaq/netex/utils/BlockMenuUtil.java")
line_operation_util = read("src/main/java/com/balugaq/netex/utils/LineOperationUtil.java")
whitelisted_grabber = read("src/main/java/com/balugaq/netex/api/atrributes/WhitelistedGrabber.java")
vanilla_pusher = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkVanillaPusher.java")
vanilla_grabber = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkVanillaGrabber.java")
network_remote = read("src/main/java/io/github/sefiraat/networks/slimefun/tools/NetworkRemote.java")
network_root = read("src/main/java/io/github/sefiraat/networks/network/NetworkRoot.java")
network_node = read("src/main/java/io/github/sefiraat/networks/network/NetworkNode.java")
quantum_network_storage = read("src/main/java/io/github/sefiraat/networks/network/barrel/NetworkStorage.java")
network_pusher = read("src/main/java/io/github/sefiraat/networks/slimefun/network/pusher/AbstractNetworkPusher.java")
readme = read("README.md")
networks_drawer = read("src/main/java/com/ytdd9527/networksexpansion/implementation/machines/unit/NetworksDrawer.java")
fluffy_barrel = read("src/main/java/io/github/sefiraat/networks/network/barrel/FluffyBarrel.java")
root_ready_event = read("src/main/java/com/balugaq/netex/api/events/NetworkRootReadyEvent.java")
network_controller = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkController.java")
abstract_network_pusher = read("src/main/java/io/github/sefiraat/networks/slimefun/network/pusher/AbstractNetworkPusher.java")
recipe_aware_pusher_planner = read("src/main/java/io/github/sefiraat/networks/slimefun/network/pusher/RecipeAwarePusherPlanner.java")
network_monitor = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkMonitor.java")
quantum_cache = read("src/main/java/io/github/sefiraat/networks/network/stackcaches/QuantumCache.java")
quantum_workbench = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkQuantumWorkbench.java")
linker_grid = read("src/main/java/com/balugaq/netex/integrations/logitech/LinkerGrid.java")
doctor = read("src/main/java/io/github/sefiraat/networks/diagnostics/NetworksDoctor.java")
doctor_bridge = read("src/main/java/io/github/sefiraat/networks/diagnostics/LegacyDoctorBridge.java")
runtime_compatibility = read("src/main/java/io/github/sefiraat/networks/compatibility/RuntimeCompatibility.java")
supported_plugins = read("src/main/java/io/github/sefiraat/networks/managers/SupportedPluginManager.java")
ie2_integration = read("src/main/java/io/github/sefiraat/networks/integrations/infinityexpansion2/InfinityExpansion2Integration.java")
ie2_barrel = read("src/main/java/io/github/sefiraat/networks/network/barrel/InfinityExpansion2Barrel.java")
barrel_identity = read("src/main/java/io/github/sefiraat/networks/network/stackcaches/BarrelIdentity.java")
barrel_type = read("src/main/java/io/github/sefiraat/networks/network/barrel/BarrelType.java")
localization_service = read("src/main/java/com/ytdd9527/networksexpansion/core/services/LocalizationService.java")
network_object = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkObject.java")
network_directional = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkDirectional.java")
advanced_directional = read("src/main/java/com/ytdd9527/networksexpansion/core/items/machines/AdvancedDirectional.java")
feedback_sendable = read("src/main/java/com/balugaq/netex/api/interfaces/FeedbackSendable.java")
universal_verifier = read("scripts/verify_universal_jar.py")
transfer_utils = read("src/main/java/io/github/sefiraat/networks/utils/NetworkTransferUtils.java")
transfer_audit = read("src/main/java/io/github/sefiraat/networks/utils/TransferAudit.java")
data_storage = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DataStorage.java")
recovery_journal = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerRecoveryJournal.java")
backup_manager = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DatabaseBackupManager.java")
storage_adapter = read("src/main/java/io/github/sefiraat/networks/integrations/storage/StorageAdapter.java")
storage_adapter_registry = read("src/main/java/io/github/sefiraat/networks/integrations/storage/StorageAdapterRegistry.java")
control_x = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkControlX.java")
quantum_storage = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkQuantumStorage.java")
abstract_transfer = read("src/main/java/com/ytdd9527/networksexpansion/core/items/machines/AbstractTransfer.java")
auto_crafter = read("src/main/java/com/ytdd9527/networksexpansion/core/items/machines/AutoCrafter.java")
item_request = read("src/main/java/io/github/sefiraat/networks/network/stackcaches/ItemRequest.java")
auto_crafter_batch_planner = read("src/main/java/com/ytdd9527/networksexpansion/core/items/machines/AutoCrafterBatchPlanner.java")
smart_crafting = read("src/main/java/com/ytdd9527/networksexpansion/implementation/machines/networks/advanced/SmartNetworkCraftingGridNewStyle.java")
crafting_grid = read("src/main/java/io/github/sefiraat/networks/slimefun/network/grid/NetworkCraftingGrid.java")
network_import = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkImport.java")
network_export = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkExport.java")
network_grabber = read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkGrabber.java")
advanced_import = read("src/main/java/com/ytdd9527/networksexpansion/implementation/machines/networks/advanced/AdvancedImport.java")
advanced_export = read("src/main/java/com/ytdd9527/networksexpansion/implementation/machines/networks/advanced/AdvancedExport.java")
network_grid = read("src/main/java/io/github/sefiraat/networks/slimefun/network/grid/NetworkGrid.java")
crafting_grid_new = read("src/main/java/com/ytdd9527/networksexpansion/implementation/machines/networks/advanced/NetworkCraftingGridNewStyle.java")
recipe_registry = read("src/main/java/com/balugaq/netex/api/helpers/SupportedCraftingTableRecipes.java")
runtime_stability = read("RUNTIME_STABILITY.md")
main_flex_group = read("src/main/java/io/github/sefiraat/networks/slimefun/groups/MainFlexGroup.java")
setup_util = read("src/main/java/com/ytdd9527/networksexpansion/setup/SetupUtil.java")
text_util = read("src/main/java/com/ytdd9527/networksexpansion/utils/TextUtil.java")
item_differenter = read("src/main/java/com/ytdd9527/networksexpansion/implementation/machines/manual/ItemDifferenter.java")
vanilla_inventory_wrapper = read("src/main/java/com/balugaq/netex/api/data/VanillaInventoryWrapper.java")
java_sources = "\n".join(p.read_text(encoding="utf-8") for p in (ROOT / "src/main/java").rglob("*.java"))

# Stable world/plugin identity.
require("Preserved data contract" in runtime_stability
        and "Slimefun Legacy is the primary" in runtime_stability
        and "Do not use `/reload`" in runtime_stability,
        "runtime stability and staging contract is missing")
require(plugin.get("name") == "Networks", "plugin name must remain Networks")
require(plugin.get("main") == "io.github.sefiraat.networks.Networks", "main class changed")
require(plugin.get("depend") == ["Slimefun"], "plugin must depend on Slimefun by its stable plugin name")
require(str(plugin.get("api-version")) == "1.21", "api-version must remain 1.21")
require("networks.commands.doctor" in (plugin.get("permissions") or {}), "Networks Doctor permission is missing")
require(config.get("language") == "en-US", "default language must be en-US")
require(config.get("auto-update") is False, "automatic JAR replacement must remain disabled")
require(config.get("compatibility", {}).get("synchronized-machine-tickers") is True,
        "synchronized machine tickers must be the safe default")
require(config.get("compatibility", {}).get("allow-unknown-slimefun-core") is False,
        "unknown Slimefun cores must fail closed by default")
require(config.get("doctor", {}).get("max-auto-scan-entries") == 512,
        "bounded automatic Doctor scan budget must default to 512 entries")
require(config.get("features", {}).get("network-monitor-inspector", {}).get("enabled") is True,
        "Network Monitor topology inspector must default to enabled")
require(config.get("features", {}).get("network-monitor-inspector", {}).get("highlight-connected-nodes") is True,
        "Network Monitor node highlighting must default to enabled")
require(config.get("features", {}).get("network-monitor-inspector", {}).get("highlight-seconds") == 10,
        "Network Monitor highlight duration must default to 10 seconds")
softdepend = plugin.get("softdepend") or []
for optional_plugin in ["InfinityExpansion2", "SlimeHUDPlus", "JustEnoughGuide", "LogiTech"]:
    require(optional_plugin in softdepend, f"optional integration is missing from softdepend: {optional_plugin}")

# Java/Paper/exact-core build contract.
require('version = "2.1.112-Legacy-1.0"' in build, "project version is not 1.0 Legacy")
require('archiveVersion.set("2.1.112-1.0")' in build,
        "Gradle output filename must be Networks-Legacy-2.1.112-1.0.jar without duplicate Legacy")
require("options.release.set(21)" in build, "Java 21 release target is missing")
require("languageVersion.set(JavaLanguageVersion.of(21))" in build, "Java 21 Gradle toolchain is missing")
require("paper-api:1.21.11-R0.1-SNAPSHOT" in build, "Paper 1.21.11 API baseline is missing")

public_version_match = re.search(r'^version = "([^"]+)"$', build, re.MULTILINE)
require(public_version_match is not None, "public Gradle version is missing")
public_version = public_version_match.group(1) if public_version_match else ""
require(
    f'VERSION: "{public_version}"' in build_workflow
    and f'OUTPUT_NAME: "SF_Networks{public_version}.jar"' in build_workflow
    and f'VERSION: "{public_version}"' in compatibility_workflow
    and f'OUTPUT_NAME: "SF_Networks{public_version}.jar"' in compatibility_workflow,
    "Gradle/workflow public version markers are inconsistent",
)
require(f"## {public_version}" in changelog, "current public version is missing from CHANGELOG.md")
require("compileOnly(files(slimefunCoreJar))" in build, "exact local Slimefun core dependency is missing")
for alias in ["slimefunCoreJar", "SLIMEFUN_CORE_JAR", "slimefunLegacyJar", "SLIMEFUN_LEGACY_JAR", "SLIMEFUN_COMPATIBILITY_JAR"]:
    require(alias in build, f"exact-core dependency alias missing: {alias}")
require("com.github.SlimefunGuguProject:Slimefun4:" not in build, "a remote Gugu core dependency is still present")
require("io.github.thebusybiscuit:Slimefun4:" not in build, "a remote official core dependency is still present")
require("GuizhanLibPlugin" not in build, "GuizhanLibPlugin build dependency is still present")
require('providers.gradleProperty("jegJar")' in build
        and 'providers.environmentVariable("JEG_JAR")' in build
        and "compileOnly(files(maintainedJegJar))" in build,
        "verified local JEG dependency override is missing")
jeg_download = read("scripts/download_jeg.sh")
require("8456be1a05715f38536f217ad2136aff18e38b6e9591a41c9814e89d0576253a" in jeg_download
        and "SF_JustEnoughGuide2.1.67.jar" in jeg_download
        and "RecipeCompleteProvider.class" in jeg_download
        and "--retry-all-errors" in jeg_download,
        "pinned retrying JEG release downloader is missing")
require(workflow.count("bash scripts/download_jeg.sh") >= 2
        and workflow.count('-PjegJar="$JEG_JAR"') >= 2,
        "JEG CI download/override is not wired into compatibility and release builds")
require('providers.gradleProperty("strictDeprecation")' in build
        and 'options.compilerArgs.add("-Werror")' in build,
        "strict Legacy deprecation compiler gate is missing")
require('strict_deprecation: "true"' in compatibility_workflow
        and '-PstrictDeprecation="${{ matrix.strict_deprecation }}"' in compatibility_workflow
        and "-PstrictDeprecation=true" in build_workflow,
        "Legacy/release deprecation warnings are not release-blocking")
legacy_custom_item_stack_files = [
    str(path.relative_to(ROOT))
    for path in (ROOT / "src/main/java").rglob("*.java")
    if "io.github.thebusybiscuit.slimefun4.libraries.dough.items.CustomItemStack"
    in path.read_text(encoding="utf-8")
]
require(
    not legacy_custom_item_stack_files,
    "deprecated Slimefun Dough CustomItemStack alias returned in: "
    + ", ".join(legacy_custom_item_stack_files),
)
require("services.gradle.org/distributions/gradle-9.9.2-bin.zip" in wrapper, "verified Gradle 9.9.2 wrapper URL is missing")
require("distributionSha256Sum=971fcd7150ca4ba04852c0b2ca0d2d0ab9468e14b03473eab19528809914c76b" in wrapper, "official Gradle 9.9.2 distribution checksum is missing")
require("extends RecipeChoice.ExactChoice" not in simple_recipe_choice,
        "SimpleRecipeChoice still extends final RecipeChoice.ExactChoice")
require("implements RecipeChoice" in simple_recipe_choice, "SimpleRecipeChoice no longer implements RecipeChoice")
# Public release metadata must move as one unit so JAR/plugin/workflow versions cannot drift.
require(public_version == "1.0.78", "stable release version must be 1.0.78")
require('version = "1.0.78"' in build, "stable Gradle version must be 1.0.78")
require('VERSION: "1.0.78"' in build_workflow
        and 'OUTPUT_NAME: "SF_Networks1.0.78.jar"' in build_workflow,
        "stable workflow version/JAR name must be 1.0.78")
require('VERSION: "1.0.78"' in compatibility_workflow
        and 'OUTPUT_NAME: "SF_Networks1.0.78.jar"' in compatibility_workflow,
        "stable compatibility version/JAR name must be 1.0.78")
require("!contains(env.VERSION, '-rc')" in build_workflow,
        "RC builds must never publish a release even on manual/tag events")
release_definition = yaml.safe_load(build_workflow)
release_jobs = release_definition.get("jobs", {})
publish_job = release_jobs.get("publish", {})
required_release_jobs = {
    "compatibility", "paper26_3_compile", "build", "paper26_3_runtime", "paper26_3_194_runtime",
}
require(required_release_jobs <= set(publish_job.get("needs", [])),
        "publication must wait for Legacy, Gugu, build/Purpur and native Paper gates")
require(all(not release_jobs.get(name, {}).get("if") for name in
            ("paper26_3_compile", "paper26_3_runtime", "paper26_3_194_runtime")),
        "native Paper and source gates must also execute on stable publication events")
publish_condition = publish_job.get("if", "")
require("github.repository == 'wickidcow/SF_NetworksExp'" in publish_condition
        and "github.event_name == 'push'" in publish_condition
        and "github.event.repository.default_branch" in publish_condition
        and "startsWith(github.ref, 'refs/tags/v')" in publish_condition
        and "always()" not in publish_condition,
        "publication must require successful gates and the canonical master/tag context")
require(release_definition.get("permissions", {}).get("contents") == "read"
        and publish_job.get("permissions", {}).get("contents") == "write",
        "only the final publication job may request repository write permission")
publish_commands = "\n".join(step.get("run", "") for step in publish_job.get("steps", []))
require('test "$GITHUB_REF_NAME" = "v${VERSION}"' in publish_commands
        and 'gh release create "$TAG" "dist/$OUTPUT_NAME"' in publish_commands
        and '--target "$GITHUB_SHA"' in publish_commands
        and '--notes-file "docs/releases/${VERSION}.md"' in publish_commands,
        "publication must validate the tag and use the exact tested revision/JAR and release notes")
require("--clobber" not in build_workflow and "delete-asset" not in build_workflow,
        "existing published release assets must remain immutable")
require(not any("gh release create" in step.get("run", "")
                for name, job in release_jobs.items() if name != "publish"
                for step in job.get("steps", [])),
        "a build job must never publish before downstream runtime checks")
require("actions/upload-artifact@v7" in compatibility_workflow
        and "name: slimefun-legacy-core" in compatibility_workflow
        and "Slimefun-Legacy-Core.jar" in compatibility_workflow,
        "compatibility workflow must preserve the exact tested Legacy core JAR")
require("actions/download-artifact@v8" in build_workflow
        and "name: slimefun-legacy-core" in build_workflow
        and "Slimefun-Legacy-Core.jar" in build_workflow,
        "release workflow must consume the exact tested Legacy core JAR")
require("repository: wickidcow/Slimefun-Legacy" not in build_workflow
        and "build_slimefun_core.sh .ci/slimefun-core legacy" not in build_workflow,
        "release packaging must not rebuild a moving Slimefun Legacy branch")
require("if: needs.compatibility.result == 'success'" in build_workflow,
        "release packaging must run only after the compatibility workflow succeeds")

# The primary Legacy build supplies the release JAR. Gugu is the only external core.
matrix = yaml.safe_load(compatibility_workflow)["jobs"]["compatibility"]["strategy"]["matrix"]
rows = matrix.get("include", [])
targets = {row.get("key"): row for row in rows}
require(set(matrix) == {"include"} and len(rows) == 2 and set(targets) == {"legacy", "gugu"},
        "expected only the primary Legacy build and Gugu compatibility check")
legacy = targets.get("legacy", {})
gugu = targets.get("gugu", {})
require(legacy.get("repository") == "wickidcow/Slimefun-Legacy"
        and re.fullmatch(r"[0-9a-f]{40}", str(legacy.get("ref", "")))
        and legacy.get("core_java") == "25" and legacy.get("strict_deprecation") == "true",
        "the release core must use pinned Slimefun Legacy with strict Java 25 checks")
require(gugu.get("repository") == "SlimefunGuguProject/Slimefun4"
        and gugu.get("ref") == "master" and gugu.get("core_java") == "21",
        "the upstream compatibility check must build Gugu master with Java 21")
workflow_invariants = [
    'name: Set up Java 21 for Networks',
    'java-version: "21"',
    '-PslimefunCoreJar=',
    "verify_legacy_compatibility.py",
    "verify_java21_bytecode.py",
    "workflow_call:",
    "uses: ./.github/workflows/compatibility.yml",
    "needs: compatibility",
    "verify_universal_jar.py",
    "Networks-Legacy-2.1.112-1.0",
]
for required in workflow_invariants:
    require(required in workflow, f"workflow invariant missing: {required}")

# Single-root, native-guide compatibility.
for native_group in [
    "ExpansionItemsMenus.MENU_ITEMS",
    "ExpansionItemsMenus.MENU_CARGO_SYSTEM",
    "ExpansionItemsMenus.MENU_FUNCTIONAL_MACHINE",
    "ExpansionItemsMenus.MENU_TROPHY",
]:
    require(native_group in main_flex_group, f"Networks root guide is missing native expansion link: {native_group}")
require("SlimefunGuide.openItemGroup" in main_flex_group,
        "Networks root guide must use Slimefun's native item-group renderer")
require("MAIN_ITEM_GROUP.register" not in setup_util,
        "duplicate Networks Expansion root category is still registered")
require("SetupUtil::setupMenu" not in setup_util,
        "legacy delayed custom guide registration is still enabled")
require("Main Item Group" not in locale_text and "Sub Menu " not in locale_text,
        "placeholder expansion guide names remain player-facing")

# Runtime compatibility and thread ownership.
require('MINIMUM_MINECRAFT = "1.21.11"' in runtime_compatibility, "Minecraft runtime floor is missing")
require("MINIMUM_JAVA = 21" in runtime_compatibility, "Java runtime floor is missing")
require("SLIMEFUN_LEGACY" in runtime_compatibility, "Legacy runtime detection is missing")
require("SLIMEFUN_GUGU" in runtime_compatibility, "Gugu runtime detection is missing")
require('city.norain.slimefun4.api.menu.UniversalMenu' in runtime_compatibility,
        "Gugu runtime marker class is missing")
require('io.github.thebusybiscuit.slimefun4.api.diagnostics.AddonDoctor' in runtime_compatibility,
        "Legacy runtime marker class is missing")
require('plugin.getClass().getClassLoader()' in runtime_compatibility,
        "runtime core detection must use the Slimefun plugin classloader")
for forbidden in [
    "runTaskAsynchronously",
    "runTaskLaterAsynchronously",
    "runTaskTimerAsynchronously",
    "scheduleAsyncDelayedTask",
    "scheduleAsyncRepeatingTask",
]:
    require(forbidden not in java_sources, f"unsafe Bukkit asynchronous scheduling remains: {forbidden}")
require("useSynchronizedMachineTickers()" in java_sources, "machine ticker synchronization bridge is missing")
require(feedback_sendable.count("SUBSCRIBED_LOCATIONS.isEmpty()") == 2
        and feedback_sendable.count("SUBSCRIBED_LOCATIONS.entrySet()") == 2
        and "SUBSCRIBERS_BY_LOCATION" not in feedback_sendable
        and "SUBSCRIBED_LOCATIONS.computeIfPresent" in feedback_sendable
        and "return locations.isEmpty() ? null : locations;" in feedback_sendable
        and "for (UUID uuid : SUBSCRIBED_LOCATIONS.keySet())" not in feedback_sendable,
        "machine feedback must honor public-map mutations, skip empty subscriptions, and release unused entries")
legacy_getsfitem_files = [
    str(path.relative_to(ROOT))
    for path in (ROOT / "src/main/java").rglob("*.java")
    if "StorageCacheUtils.getSfItem(" in path.read_text(encoding="utf-8")
]
require(
    not legacy_getsfitem_files,
    "deprecated-for-removal StorageCacheUtils.getSfItem call returned in: "
    + ", ".join(legacy_getsfitem_files),
)
require("BlockStorage.getInventory(" not in java_sources,
        "deprecated BlockStorage inventory lookup returned")
require("HIDE_ADDITIONAL_TOOLTIP" not in java_sources,
        "deprecated HIDE_ADDITIONAL_TOOLTIP compatibility wrapper returned")
require("research.getCost()" not in read("src/main/java/com/balugaq/netex/api/groups/TypeItemGroup.java")
        and "research.getLevelCost()" in read("src/main/java/com/balugaq/netex/api/groups/TypeItemGroup.java"),
        "TypeItemGroup returned to deprecated Research#getCost()")

require("getStoredItems()" not in networks_drawer
        and "copyStoredItems()" in networks_drawer,
        "Networks Drawer returned to deprecated StorageUnitData#getStoredItems()")

modern_lore_sources = [
    "src/main/java/com/balugaq/netex/api/helpers/Icon.java",
    "src/main/java/com/balugaq/netex/integrations/logitech/LinkerGrid.java",
    "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/managers/CrafterManager.java",
    "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/managers/DrawerManager.java",
    "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/managers/QuantumManager.java",
    "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/unit/NetworksDrawer.java",
    "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/viewer/ItemFlowViewer.java",
    "src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkDirectional.java",
    "src/main/java/io/github/sefiraat/networks/utils/Theme.java",
]
legacy_lore_sources = [
    path for path in modern_lore_sources
    if ".setLore(" in read(path) or ".getLore(" in read(path)
]
require(
    not legacy_lore_sources,
    "deprecated ItemMeta string lore API returned in: " + ", ".join(legacy_lore_sources),
)
require(
    'Public Bungee ChatColor getter retained for addon compatibility.' in read(
        "src/main/java/io/github/sefiraat/networks/utils/Theme.java"
    ),
    "Theme public ChatColor compatibility boundary is undocumented",
)
require("org.bukkit.ChatColor" not in network_monitor,
        "Network Monitor returned to deprecated Bukkit ChatColor")
require(
    "net.kyori.adventure.text.Component" in text_util
    and "LegacyComponentSerializer" in text_util
    and "public static @NotNull Component component" in text_util
    and "public static @NotNull List<Component> components" in text_util
    and "public static @NotNull String legacy" in text_util,
    "Adventure-backed legacy text bridge is missing",
)
require("isFireResistant()" not in item_differenter
        and "hasLocationName()" not in item_differenter
        and "getLocationName()" not in item_differenter
        and "hasCustomModelData()" not in item_differenter
        and "getCustomModelData()" not in item_differenter
        and "getBasePotionData()" not in item_differenter
        and "StackUtils.IS_1_20_5" not in item_differenter
        and "StackUtils.IS_1_21" not in item_differenter
        and "ItemMetadataCompatibility.isNamedFireResistant(meta)" in item_differenter
        and "hasCustomModelDataComponent()" in item_differenter
        and "sameCustomModelData(" in item_differenter
        and "getBasePotionType()" in item_differenter,
        "Item Differenter returned to deprecated or obsolete item-meta comparison APIs")
require("getCapacityLong() < recipe.getConsumeEnergy()" in read("src/main/java/com/ytdd9527/networksexpansion/core/items/machines/AbstractManualCrafter.java"),
        "manual crafter returned to deprecated int energy-capacity checks")
require("powerNode.getChargeLong(node)" in network_root
        and "powerNode.removeCharge(node, toRemove)" in network_root
        and "long removed = 0L" in network_root
        and "final long toRemove" in network_root,
        "NetworkRoot returned to int-narrowed energy removal")
require('@SuppressWarnings("deprecation")\npublic class NetworkRoot' not in network_root,
        "NetworkRoot returned to a class-wide deprecation suppression")
require("getStoredItems()" not in network_root
        and "getStoredItemsDirectly()" in network_root,
        "NetworkRoot returned to allocating deprecated drawer snapshots")
require("getOutputAbleBarrels()" in read("src/main/java/com/balugaq/netex/integrations/logitech/LinkerGrid.java")
        and "getOutputAbleCargoStorageUnitDatas()" in read("src/main/java/com/balugaq/netex/integrations/logitech/LinkerGrid.java"),
        "LogiTech linker returned to deprecated storage views")
require("getChargeLong(location)" in read("src/main/java/com/balugaq/netex/utils/LineOperationUtil.java")
        and "getCapacityLong()" in read("src/main/java/com/balugaq/netex/utils/LineOperationUtil.java")
        and "component.addCharge(location, gen)" in read("src/main/java/com/balugaq/netex/utils/LineOperationUtil.java"),
        "line power output returned to int energy APIs")
require("getCapacityLong()" in read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkPowerOutlet.java")
        and "final long gen" in read("src/main/java/io/github/sefiraat/networks/slimefun/network/NetworkPowerOutlet.java"),
        "Network Power Outlet returned to int energy APIs")
runtime_compatibility_source = read("src/main/java/io/github/sefiraat/networks/compatibility/RuntimeCompatibility.java")
require("plugin.getDescription()" not in runtime_compatibility_source
        and "slimefun.getDescription()" not in runtime_compatibility_source
        and "getPluginMeta()" in runtime_compatibility_source,
        "runtime compatibility returned to deprecated plugin metadata")
require("net.md_5.bungee.api" not in main_flex_group
        and "ClickEvent.openUrl" in main_flex_group,
        "Networks root guide returned to deprecated Bungee chat APIs")
blueprint_migration = read("src/main/java/io/github/sefiraat/networks/diagnostics/LegacyBlueprintSchemaMigration.java")
require("org.bukkit.ChatColor" not in blueprint_migration
        and ".setDisplayName(" not in blueprint_migration
        and ".setLore(" not in blueprint_migration
        and ".getDisplayName()" not in blueprint_migration
        and ".getLore()" not in blueprint_migration
        and "meta.displayName(" in blueprint_migration
        and "meta.lore(" in blueprint_migration,
        "blueprint migration returned to deprecated text APIs")
require("getBasePotionData()" not in vanilla_inventory_wrapper
        and "PotionData" not in vanilla_inventory_wrapper
        and "MinecraftVersion.V1_20_5" not in vanilla_inventory_wrapper
        and "getBasePotionType()" in vanilla_inventory_wrapper,
        "Vanilla inventory wrapper returned to the removed pre-1.20.5 potion API")
require("DEFAULT_LANGUAGE = \"en-US\"" in networks_java, "Networks default language is not en-US")
require("GuizhanUpdater" not in networks_java, "automatic Guizhan updater code is still present")
require("PinyinHelper" not in java_sources, "Pinyin runtime search remains in Java sources")
require("net.guizhanss.guizhanlib" not in java_sources, "GuizhanLib runtime imports remain in Java sources")

# Runtime registry/database/blueprint hardening.
require("ConcurrentHashMap" in network_storage and "unregisterChunk" in network_storage,
        "thread-safe per-chunk network registry is missing")
require("removeRuntimeState" in java_sources, "controller runtime-state cleanup is missing")
require("Networks-Database-Worker" in query_queue, "single database worker is missing")
require("isWorkerRunning" in query_queue and "shutdown(long timeoutMillis)" in query_queue,
        "bounded database shutdown diagnostics are missing")
require("CREATE UNIQUE INDEX IF NOT EXISTS" in data_source, "drawer uniqueness migration is missing")
drawer_stock_fold = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerLegacyStockFold.java")
drawer_startup_transaction = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerStartupTransaction.java")
drawer_runtime_transaction = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerRuntimeTransaction.java")
drawer_startup_observation = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerTextureStartupObservation.java")
drawer_core_bridge = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerTextureCoreBridge.java")
require("DrawerTextureCoreBridge.requireOrdinaryStartup(Networks.getInstance())" in data_source
        and data_source.index("DrawerDatabaseLease.acquire(dataPath)") < data_source.index("DrawerTextureStartupGuard.requireClear(dataPath)") < data_source.index("startupObservation.verify();") < data_source.index("DatabaseBackupManager.createStartupBackup(dataPath")
        and data_source.index("startupObservation.verify();") < data_source.index("DriverManager.getConnection(")
        and 'Status.PENDING : Status.UNAVAILABLE' in drawer_startup_observation
        and 'status != DrawerTextureStartupObservation.Status.NO_PENDING_CHECKPOINT' in drawer_core_bridge,
        "drawer startup must establish core observation under owner lease before database mutation; legacy false is unavailable")
drawer_generation_source = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerStartupGeneration.java")
drawer_boot_source = read("src/main/java/io/github/sefiraat/networks/Networks.java")
require("this(productionStartupObservation());" in data_source
        and "Networks.claimDrawerDatabaseStartup()" in data_source
        and data_source.index("Networks.claimDrawerDatabaseStartup()") < data_source.index("connect(java.util.Objects.requireNonNull(startupObservation))")
        and data_source.count("!current.getAsBoolean()") >= 2
        and drawer_boot_source.index("generation.beginOrdinaryDatabaseStartup()") < drawer_boot_source.index("queryQueue.startThread()") < drawer_boot_source.index("dataSource = new DataSource()")
        and "generation.claimOrdinaryDatabaseOpen()" in drawer_boot_source
        and "drawerStartupGeneration == generation" in drawer_boot_source
        and "generation.publishDatabaseRuntime()" in drawer_boot_source
        and "phase.compareAndSet(Phase.DATABASE_STARTING, Phase.DATABASE_OPENING)" in drawer_generation_source
        and "phase.compareAndSet(Phase.DATABASE_OPENING, Phase.RUNTIME)" in drawer_generation_source,
        "ordinary drawer startup must consume one current generation permit before filesystem access")
drawer_template_persistence = read("src/main/java/com/ytdd9527/networksexpansion/utils/databases/DrawerTemplatePersistence.java")
require("DrawerLegacyStockFold.fold(connection);" in data_source
        and "DrawerLegacyStockFold.requireKnownSchema(connection);" in data_source
        and "FROM main.ItemStored GROUP BY ContainerID, ItemID" in drawer_stock_fold
        and "SUM(CAST(Amount AS INTEGER))" in drawer_stock_fold
        and "requireKnownSchema(connection);" in drawer_stock_fold
        and "pragma_foreign_key_list" in drawer_stock_fold
        and "sqlite_temp_master" in drawer_stock_fold
        and "actual + \" EXCEPT \" + expected" in drawer_stock_fold
        and "expected + \" EXCEPT \" + actual" in drawer_stock_fold
        and "(SELECT count(*) FROM temp.Networks_ItemStored_Merged)" in drawer_stock_fold,
        "duplicate drawer row merge, owner/item conservation, or schema admission is missing")
require("DrawerStartupTransaction.execute(connection, () -> {" in data_source
        and "if (!connection.getAutoCommit())" in drawer_startup_transaction
        and "connection.commit();" in drawer_startup_transaction
        and "connection.rollback();" in drawer_startup_transaction
        and "throw failure;" in drawer_startup_transaction
        and "throw failure;\n        }\n        connection.setAutoCommit(true);" in drawer_startup_transaction,
        "drawer startup transaction must not restore auto-commit after failure")
require("ON CONFLICT(ContainerID, ItemID) DO UPDATE" in data_source, "atomic drawer UPSERT is missing")
require("highestUsedId" in data_source, "database counter recovery is missing")
require("readLegacyRecipe" in blueprint_type and "readCurrentRecipe" in blueprint_type,
        "version-tolerant blueprint decoder is missing")
require("BlueprintInstance.INVALID" in blueprint_type, "malformed blueprint fail-closed result is missing")
require("getOwnerProfile()" not in stack_utils and "getOwningPlayer()" not in stack_utils,
        "skull comparison still uses a profile API that can perform remote resolution")
require("getLocallySerializedSkullProfile" in stack_utils and "meta.serialize()" in stack_utils,
        "local-only serialized skull profile comparison is missing")
require("return !Objects.equals(instanceOne.getBaseColor(), instanceTwo.getBaseColor())" in stack_utils,
        "shield metadata comparison still rejects equal shields")
require("source.clone()" in transfer_utils and "root.addItemStack0(accessor, offered)" in transfer_utils,
        "clone-and-commit network transfer helper is missing")

# Preserve classic Networks storage-routing semantics.
legacy_withdraw_start = network_root.find("public ItemStack getItemStack(@NotNull ItemRequest request)")
legacy_withdraw_end = network_root.find("public static void addAmount", legacy_withdraw_start)
legacy_withdraw = network_root[legacy_withdraw_start:legacy_withdraw_end]
accessor_withdraw_start = network_root.find("public ItemStack getItemStack0(@NotNull Location accessor")
accessor_withdraw_end = network_root.find("public void addItem(@NotNull Location accessor", accessor_withdraw_start)
accessor_withdraw = network_root[accessor_withdraw_start:accessor_withdraw_end]
require(legacy_withdraw_start >= 0 and accessor_withdraw_start >= 0,
        "network withdrawal methods are missing")
require(legacy_withdraw.find("// Cells") < legacy_withdraw.find("// Crafters")
        < legacy_withdraw.find("getAdvancedGreedyBlockMenus()")
        < legacy_withdraw.find("// Greedy Blocks")
        < legacy_withdraw.find("Deep storage after loose network inventory"),
        "deprecated network withdrawal no longer follows classic Cells -> Crafters -> Greedy -> deep-storage priority")
require(accessor_withdraw.find("// Cells") < accessor_withdraw.find("// Crafters")
        < accessor_withdraw.find("for (Location greedyLocation : advancedGreedyBlocks)")
        < accessor_withdraw.find("// Greedy Blocks")
        < accessor_withdraw.find("getPersistentAccessHistory(accessor)")
        < accessor_withdraw.find("Deep storage after loose network inventory"),
        "network withdrawal no longer follows classic Cells -> Crafters -> Greedy -> cached deep-storage -> deep-storage priority")
deposit_start = network_root.find("public void addItemStack0(@NotNull Location accessor")
deposit_end = network_root.find("public void addTransportInputMiss", deposit_start)
deposit_path = network_root[deposit_start:deposit_end]
require(deposit_start >= 0 and deposit_end > deposit_start,
        "network deposit method is missing")
require("for (Location greedyLocation : advancedGreedyBlocks)" in deposit_path
        and "for (Location greedyLocation : greedyBlocks)" in deposit_path
        and "for (Location cellLocation : cells)" in deposit_path
        and "StorageCacheUtils.getMenu(greedyLocation)" in deposit_path
        and "StorageCacheUtils.getMenu(cellLocation)" in deposit_path
        and "getAdvancedGreedyBlockMenus()" not in deposit_path
        and "getGreedyBlockMenus()" not in deposit_path
        and "getCellMenus()" not in deposit_path,
        "network deposit hot path must traverse topology locations without temporary BlockMenu sets")
require("collectMonitorStorageTargets" in network_root
        and "NetworkDirectional.VALID_FACES" in network_root
        and "collectMonitorStorageTargets(this.inputOnlyMonitors, true)" in network_root
        and "collectMonitorStorageTargets(this.outputOnlyMonitors, true)" in network_root
        and "face == BlockFace.SELF" in network_root,
        "Network Monitor automatic adjacent-storage discovery or directional input/output monitor routing is missing")
require("NetworkTransferUtils.moveNetworkItemIntoMenu" in network_pusher,
        "Network Pusher no longer actively withdraws from the network into an adjacent Slimefun menu")
require('new IntRangeSetting(this, "recipe_buffer_batches", 1, DEFAULT_RECIPE_BUFFER_BATCHES, 64);' in network_pusher,
        "Network Pusher recipe_buffer_batches must use IntRangeSetting(min, defaultValue, max) ordering")
require("targetBlock.getZ(),\n            template);" in network_pusher
        and "targetBlock.getZ(),\n            template.clone());" not in network_pusher,
        "Network Pusher backoff keys must reuse the already-cloned template snapshot")
require("private @NotNull List<PushRequest> collectPushRequests" in network_pusher
        and "new ArrayList<>(itemSlots.length)" in network_pusher
        and "for (PushRequest existing : requests)" in network_pusher
        and "requests.add(new PushRequest(template, perSlotLimit))" in network_pusher
        and "new LinkedHashMap" not in network_pusher
        and "new ArrayList<>(pushRequests.entrySet())" not in network_pusher,
        "Network Pusher request planning must avoid per-tick map/entry-copy churn")
require("ItemStack[] templates = null" in abstract_transfer
        and "int[] activeIndexes = null" in abstract_transfer
        and "ItemStack @Nullable [] collectTemplates" in abstract_transfer
        and "if (templates == null)" in abstract_transfer
        and "if (mayRotate)" in abstract_transfer
        and "return templates;" in abstract_transfer
        and "return scheduled;" in abstract_transfer
        and "Arrays.asList(" not in abstract_transfer
        and "putCursorValue(PUSH_TEMPLATE_CURSOR_MAP, location" in abstract_transfer
        and "putCursorValue(cursorMap, location, nextOffset)" in abstract_transfer
        and "new ArrayList<>(Collections.nCopies" not in abstract_transfer
        and "List<Integer> activeIndexes" not in abstract_transfer,
        "Expansion line-transfer template/cursor hot path must stay array-backed and allocation-light")
require("record LinePassCache" in abstract_transfer
        and "LinePassCache sharedLinePass = null" in abstract_transfer
        and "capturePushLinePass" in abstract_transfer
        and "PUSH_LINE_CURSOR_MAP.getOrDefault(location, 0).equals(" in abstract_transfer
        and "GRAB_LINE_CURSOR_MAP.getOrDefault(location, 0)" in abstract_transfer
        and "sharedLinePass = tryPushItem(" in abstract_transfer
        and "limitQuantity,\n                            sharedLinePass);" in abstract_transfer
        and "final boolean fullLinePass = targetBudget <= 0 || targetBudget >= config.maxDistance" in abstract_transfer
        and "reusablePass.matches(" in abstract_transfer
        and "for (BlockMenu targetMenu : reusablePass.targets())" in abstract_transfer
        and abstract_transfer.count("final List<BlockMenu> visitedTargets") >= 2
        and "new LinePassCache(\n                    direction,\n                    config.maxDistance,\n                    0,\n                    targetBudget" in abstract_transfer
        and "LINE_PASS_CACHE_MAP" not in abstract_transfer,
        "bidirectional line transfers must reuse one validated traversal for budgeted and full-line passes without retaining BlockMenu references")
require("Map<Location, IdleState> IDLE_STATE_MAP = new ConcurrentHashMap<>()" in auto_crafter
        and "AtomicInteger misses" in auto_crafter
        and "AtomicInteger skipTicks" in auto_crafter
        and "compareAndSet(remaining, remaining - 1)" in auto_crafter
        and "putIfAbsent(key, created)" in auto_crafter
        and "IDLE_MISS_MAP" not in auto_crafter
        and "IDLE_SKIP_MAP" not in auto_crafter,
        "Auto Crafter idle backoff must avoid per-tick Location/Integer churn")
require("NETWORK_LIMIT_QUANTITY_MAP.get(location)" in advanced_directional
        and "NETWORK_TRANSPORT_MODE_MAP.get(location)" in advanced_directional
        and "SELECTED_DIRECTION_MAP.get(location)" in advanced_directional
        and "private static <T> void putOwned" in advanced_directional
        and "map.replace(location, value)" in advanced_directional
        and "map.putIfAbsent(location.clone(), value)" in advanced_directional
        and "NETWORK_LIMIT_QUANTITY_MAP.remove(location)" in advanced_directional
        and "NETWORK_TRANSPORT_MODE_MAP.remove(location)" in advanced_directional
        and ".get(location.clone())" not in advanced_directional,
        "AdvancedDirectional hot-path caches must avoid per-tick Location clones and clear on break")
require("final Location location = data.getLocation();" in network_object
        and "tickHangingBlocks(location);" in network_object
        and "protected void addToRegistry(@NotNull Location location)" in network_object
        and "private void registerNow(@NotNull Location location)" in network_object,
        "NetworkObject ticker must reuse SlimefunBlockData location instead of allocating Block locations")
require("blockMenu == null ? block.getLocation() : blockMenu.getLocation()" in network_directional
        and "addToRegistry(location);" in network_directional,
        "NetworkDirectional ticker must reuse the live menu location when available")
require("LAST_TRANSFER_SERVER_TICK" not in abstract_transfer
        and "Bukkit.getCurrentTick()" not in abstract_transfer
        and "final Location location = block.getLocation();" in abstract_transfer
        and "super.onTick(blockMenu, block);" in abstract_transfer
        and "addItemHandler(new BlockTicker()" in network_directional
        and "addItemHandler(new BlockTicker()" in advanced_directional,
        "single-registered BlockTicker contract must avoid redundant per-tick transfer map work")
auto_crafter_registry_check = auto_crafter.find("addToRegistry(location);")
auto_crafter_blueprint_fast_path = auto_crafter.find(
    "final ItemStack blueprint = blockMenu.getItemInSlot(BLUEPRINT_SLOT);")
auto_crafter_preflight = auto_crafter.find("recordCraftResult(location, craftPreFlight(blockMenu));")
require(auto_crafter_registry_check >= 0
        and auto_crafter_blueprint_fast_path > auto_crafter_registry_check
        and auto_crafter_preflight > auto_crafter_blueprint_fast_path
        and "if (isEmpty(blueprint))" in auto_crafter
        and "if (withholding || isEmpty(output))" in auto_crafter
        and "final Location location = blockMenu.getLocation();" in auto_crafter,
        "Auto Crafter must preserve node registration and fast-return blueprint-less machines before preflight")
require("getOrCreateIngredientPlan(location, instance)" in auto_crafter
        and "List<IngredientRequest> plan = INGREDIENT_PLAN_MAP.get(location)" in auto_crafter
        and "INGREDIENT_PLAN_MAP.putIfAbsent(location.clone(), built)" in auto_crafter
        and "INGREDIENT_PLAN_MAP.computeIfAbsent(\n            location.clone()" not in auto_crafter,
        "Auto Crafter ingredient cache must avoid cloning Location keys on cache hits")
require("public boolean contains(@NotNull ItemStackCache requestCache, int requiredAmount)" in network_root
        and "return contains(request, request.getAmount())" in network_root,
        "NetworkRoot cached-item availability probe is missing")
require("new ItemStackCache(template)" in auto_crafter
        and "new ItemRequest(ingredient.cache(), (int) scaledAmount)" in auto_crafter
        and "root.containsAll(requests)" in auto_crafter
        and "public boolean containsAll(@NotNull ItemRequest @NotNull [] requests)" in network_root
        and "record IngredientRequest(" in auto_crafter,
        "Auto Crafter ingredient metadata caches are not reused by batched preflight/withdrawal")
require("public ItemRequest(@NotNull ItemStackCache cache, int amount)" in item_request
        and "this.itemMeta = cache.itemMeta" in item_request
        and "this.metaCached = cache.metaCached" in item_request,
        "ItemRequest cached-template constructor is missing")
require("final int[] requestedAmounts" not in auto_crafter,
        "Auto Crafter must not allocate a requested-amount scratch array per craft")
require("final ItemRequest[] requests = new ItemRequest[ingredientCount]" in auto_crafter
        and "requests[i] = new ItemRequest(ingredient.cache(), (int) scaledAmount)" in auto_crafter
        and "root.containsAll(requests)" in auto_crafter
        and "final ItemRequest request = requests[i]" in auto_crafter
        and "root.getItemStack0(location, request)" in auto_crafter
        and "root.getItemStack0(\n                location, new ItemRequest" not in auto_crafter,
        "Auto Crafter must reuse cached batched-preflight ItemRequests for withdrawal")
require("root.allowAccessInput(accessor)" in network_import
        and "FeedbackType.ROOT_LIMITING_ACCESS_INPUT" in network_import,
        "Network Import must honor the root input limiter before repeated transport work")
require("root.allowAccessOutput(accessor)" in network_export
        and "FeedbackType.ROOT_LIMITING_ACCESS_OUTPUT" in network_export,
        "Network Export must honor the root output limiter before network lookup work")
require(network_grabber.count("root.allowAccessInput(accessor)") >= 2
        and "FeedbackType.ROOT_LIMITING_ACCESS_INPUT" in network_grabber,
        "Network Grabber must stop source-slot scans when the root input limiter is active")
require(advanced_import.count("root.allowAccessInput(accessor)") >= 2
        and "FeedbackType.ROOT_LIMITING_ACCESS_INPUT" in advanced_import,
        "Advanced Import must stop occupied-slot scans when the root input limiter is active")
require(advanced_export.count("root.allowAccessOutput(accessor)") >= 2
        and "movedNow == 0" in advanced_export
        and "FeedbackType.ROOT_LIMITING_ACCESS_OUTPUT" in advanced_export,
        "Advanced Export must stop template scans when the root output limiter becomes active")
require("protected void postBreak(@NotNull BlockBreakEvent event)" in network_grid
        and "super.postBreak(event)" in network_grid
        and "CACHE_MAP.remove(event.getBlock().getLocation())" in network_grid,
        "Network Grid must release its GridCache entry when broken")
require("protected void postBreak(@NotNull BlockBreakEvent event)" in crafting_grid
        and "super.postBreak(event)" in crafting_grid
        and "CACHE_MAP.remove(event.getBlock().getLocation())" in crafting_grid,
        "Network Crafting Grid must release its GridCache entry when broken")
require("Classic storage routing" in readme
        and "Cells → crafter outputs → Greedy storage" in readme
        and "Empty Quantum Storage never auto-assigns" in readme,
        "classic storage-routing documentation is missing")
require("Monitor exposes it; Pusher feeds it." in locale_text,
        "Quantum Storage lore no longer explains Monitor/Pusher routing")
for method in [
    "moveMenuSlotIntoNetwork",
    "moveInventorySlotIntoNetwork",
    "movePlayerCursorIntoNetwork",
    "movePlayerMainHandIntoNetwork",
]:
    require(method in transfer_utils, f"explicit transfer helper missing: {method}")
require("sourceMenu.replaceExistingItem(slot, committedSource)" in transfer_utils
        and "sourceBeforeCommit = snapshotMenuSource(observedSource)" in transfer_utils
        and "observedSource.getAmount() < originalSource.getAmount()" in transfer_utils
        and "!originalSource.isSimilar(observedSource)" in transfer_utils
        and "sourceBeforeCommit.getAmount() - originalSource.getAmount()" in transfer_utils
        and "sourceMenu.replaceExistingItem(slot, sourceBeforeCommit)" in transfer_utils,
        "menu source-slot growth-safe commit/recovery is missing")
require("sourceInventory.setItem(slot, result.remainingStack())" in transfer_utils,
        "inventory source-slot commit is missing")
require("player.setItemOnCursor" in transfer_utils, "cursor source commit is missing")
require("instanceof InventoryHolder" in control_x,
        "Control X inventory-container rejection is missing")
require(control_x.find("instanceof InventoryHolder") < control_x.find("addItemStack0"),
        "Control X must reject inventory containers before network insertion")
require("invalidateStaleNode" in network_storage and "StorageCacheUtils.getSlimefunItem" in network_storage,
        "lazy stale physical-node invalidation is missing")
require("StorageUnitData.clearAccessHistory(key)" in network_storage
        and "StorageUnitData.clearAllAccessHistory()" in network_storage,
        "drawer access caches are not cleared with runtime network entries")
require("normalizeHistoryLocation" in storage_unit and "clearAllAccessHistory" in storage_unit,
        "normalized drawer access-cache lifecycle is missing")
require("StackUtils.itemsMatch(existing, incoming, true, false)" in inventory_util,
        "inventory insertion still compares partial-stack amounts")
require("blockMenu.markDirty()" in block_menu_util and "slot < 0 || slot >= blockMenu.getSize()" in block_menu_util,
        "BlockMenu transfer persistence/bounds hardening is missing")
require("getSafeTransportSlots" in block_menu_util
        and "AbstractMethodError" in block_menu_util
        and "sanitizeSlots" in block_menu_util
        and "slot < 0 || slot >= menuSize" in block_menu_util
        and "seen" in block_menu_util,
        "cross-fork Slimefun cargo-slot adapter is missing")
require("BlockMenuUtil.getSafeTransportSlots" in network_root
        and "BlockMenuUtil.getSafeTransportSlots" in fluffy_barrel
        and "BlockMenuUtil.getSafeTransportSlots" in linker_grid,
        "safe transport-slot enumeration is not applied across storage/cargo integrations")
require("if (itemRequest.getAmount() <= 0)" in fluffy_barrel
        and "long remaining = (long) itemRequest.getAmount() - received" in fluffy_barrel
        and "if (remaining <= 0)" in fluffy_barrel
        and "if (max > 0)" in fluffy_barrel,
        "Fluffy Barrel must reject nonpositive or overflowed network withdrawal amounts")
require("blockMenu.markDirty()" in vanilla_pusher and "handleFurnace" in vanilla_pusher
        and "handleBrewingStand" in vanilla_pusher,
        "vanilla cargo pusher persistence verification is missing")
require("inventory instanceof CrafterInventory" in vanilla_pusher
        and "commitIntoStorageContents(" in vanilla_pusher
        and "() -> blockMenu.getItemInSlot(INPUT_SLOT)" in vanilla_pusher
        and "blockMenu.replaceExistingItem(INPUT_SLOT, item)" in vanilla_pusher
        and "sourceChangedBeforeCommit" in vanilla_pusher
        and "source slot changed before source-side commit" in vanilla_pusher
        and "reconcileSourceRemainder(" in vanilla_pusher
        and "sourceReaderHasExpectedRemainder(" in vanilla_pusher
        and "inventory::getStorageContents" in vanilla_pusher
        and "inventory::setStorageContents" in vanilla_pusher
        and "detachedStorageClone(" in vanilla_pusher
        and "storageExactlyMatches(" in vanilla_pusher
        and "survivingInsertedAmount(" in vanilla_pusher
        and "expectedRemainder = survivingInserted >= 0" in vanilla_pusher
        and "InventoryUtil.addItem(holder.getInventory(), stack)" not in vanilla_pusher,
        "vanilla cargo pusher ordinary-inventory path must bind to the live source slot and reconcile both sides transactionally")
require("commitInventorySourceToOutput" in vanilla_grabber
        and "sourceSnapshot = detachedExactClone" in vanilla_grabber
        and "transfer = detachedExactClone(sourceSnapshot" in vanilla_grabber
        and "exactlyMatches(sourceSnapshot, destinationCurrent)" in vanilla_grabber
        and "sourceChangedBeforeCommit" in vanilla_grabber
        and "source changed before source-side commit" in vanilla_grabber
        and "the changed source was preserved" in vanilla_grabber
        and "destinationAfterRollback = destinationReader.get()" in vanilla_grabber
        and "sourceSnapshot.isSimilar(destinationAfterRollback)" in vanilla_grabber
        and "expectedSourceRemainder = sourceSnapshot.getAmount() - survivingDestinationAmount" in vanilla_grabber
        and "reconcileSourceRemainder(" in vanilla_grabber
        and "sourceRemovalAttempted" in vanilla_grabber
        and "isEmpty(current) && sourceRemovalAttempted" in vanilla_grabber
        and "sourceWriter.accept(remainder)" in vanilla_grabber
        and "sourceWriter.accept(null)" in vanilla_grabber
        and "destinationWriter.accept(null)" in vanilla_grabber
        and "source removal was attempted to prevent a duplicate" in vanilla_grabber
        and "inventory.setItem(sourceSlot, null)" not in vanilla_grabber,
        "vanilla cargo grabber must verify destination commits, preserve partial surviving amounts, and reconcile source removal failures")
require("super(!Bukkit.isPrimaryThread())" in root_ready_event,
        "NetworkRootReadyEvent thread mode is not derived from the actual caller")
require("block.getType() == Material.AIR" in network_controller
        and "!getId().equals(data.getSfId())" in network_controller,
        "stale controller ticker records are not rejected before root rebuild")
require("NetworkRoot previous = NETWORKS.put(location, candidate);" in network_controller
        and "FailureCircuitBreaker.FailureSnapshot recoverySnapshot" in network_controller
        and "FailureCircuitBreaker.FailureSnapshot previous =" not in network_controller,
        "controller rebuild success handling reuses the previous local variable name")
require('"recipe-aware-buffer-batches"' in abstract_network_pusher
        and "ChatUtils.awaitInput(player" in abstract_network_pusher
        and "RecipeAwarePusherPlanner.parseBufferedBatches(input)" in abstract_network_pusher
        and "raw.length() > 16" in recipe_aware_pusher_planner
        and "Only decimal digits are allowed" in recipe_aware_pusher_planner
        and "clickAction.isShiftClicked()" in abstract_network_pusher
        and "getRecipeBufferBatches(blockMenu.getLocation())" in abstract_network_pusher
        and "control.setAmount(bufferedBatches)" in abstract_network_pusher
        and "RECIPE_BUFFER_BATCHES.putIfAbsent(location.clone(), value)" in abstract_network_pusher
        and "StorageCacheUtils.isBlock(location, getId())" in abstract_network_pusher
        and "liveMenu == expectedMenu ? liveMenu : null" in abstract_network_pusher
        and "if (raw != null && !Integer.toString(value).equals(raw))" in abstract_network_pusher
        and "RECIPE_BUFFER_BATCHES.remove(event.getBlock().getLocation())" in abstract_network_pusher
        and "public static void resetRuntimeState()" in abstract_network_pusher
        and "RECIPE_BUFFER_BATCHES.clear()" in abstract_network_pusher
        and "FAILED_REQUEST_BACKOFF.clear()" in abstract_network_pusher
        and "AbstractNetworkPusher.resetRuntimeState()" in networks_java
        and "MIN_BUFFERED_BATCHES = 1" in recipe_aware_pusher_planner
        and "MAX_BUFFERED_BATCHES = 64" in recipe_aware_pusher_planner
        and "stepBufferedBatches" in recipe_aware_pusher_planner,
        "Recipe-Aware pusher batch target must be persisted per machine and player-adjustable")

require("candidate = cachedRoot;" in network_controller
        and "refreshStableRoot(candidate, location)" in network_controller
        and "STABLE_ROOT_REUSES.increment()" in network_controller
        and "root.invalidateRootItems()" in network_controller
        and "root.setRootPower(livePower)" in network_controller,
        "stable Network Controller ticks must reuse topology while refreshing dynamic root state")
require("FULL_TOPOLOGY_REBUILD_NANOS" in network_controller
        and "MAX_FULL_TOPOLOGY_REBUILD_NANOS" in network_controller
        and "MAX_FULL_TOPOLOGY_REBUILD_NODES" in network_controller
        and "rebuildStartedNanos = System.nanoTime()" in network_controller
        and "getFullTopologyRebuildAverageNanos()" in network_controller
        and "getFullTopologyRebuildMaxNanos()" in network_controller
        and "getFullTopologyRebuildMaxNodes()" in network_controller,
        "controller full-rebuild timing telemetry is missing")
require("stable reuses=" in doctor
        and "avg rebuild=" in doctor
        and "max rebuild=" in doctor
        and "max rebuilt nodes=" in doctor,
        "Networks Doctor controller rebuild timing telemetry is missing")
require("final Location probeLocation = baseLocation.clone();" in network_node
        and "probeLocation.setX(baseX + face.getModX())" in network_node
        and "probeLocation.setY(baseY + face.getModY())" in network_node
        and "probeLocation.setZ(baseZ + face.getModZ())" in network_node
        and "final Location testLocation = probeLocation.clone();" in network_node
        and "currentNode.nodePosition.clone().add(face.getDirection())" not in network_node,
        "full topology discovery must reuse one neighbour probe Location per visited node")
require("testDefinition.setNode(networkNode);" in network_node
        and "NetworkStorage.registerNode(testLocation, testDefinition);" not in network_node,
        "full topology discovery must not re-register definitions already returned by NetworkStorage")
require("public static @Nullable NodeDefinition getTopologyNode" in network_storage
        and "ALL_NETWORK_OBJECTS.get(lookupKey(location))" in network_storage
        and "NetworkStorage.getTopologyNode(probeLocation)" in network_node
        and "NetworkStorage.getNode(probeLocation)" not in network_node,
        "full topology discovery must use the registry-only neighbour lookup")
require("public void invalidateRootItems()" in network_root
        and "invalidateRootItems();" in network_root
        and "this.rootPower = Math.max(0L, this.rootPower - toRemove)" in network_root,
        "NetworkRoot stable-reuse invalidation or exact power accounting is missing")
require("if (!root.allowAccessInput(accessor))" in line_operation_util
        and "if (!root.allowAccessOutput(accessor))" in line_operation_util
        and "BlockMenuUtil.getSafeTransportSlots(blockMenu, ItemTransportFlow.WITHDRAW)" in line_operation_util
        and "BlockMenuUtil.getSafeTransportSlots(blockMenu, ItemTransportFlow.INSERT, template)" in line_operation_util,
        "line-transfer limiter fast paths are missing")
require("class PushAvailabilityMemo" in line_operation_util
        and "sourceUnavailable" in line_operation_util
        and "ItemRequest[] requests" in line_operation_util
        and "requestFor(int itemIndex" in line_operation_util
        and "request.setAmount(template.getMaxStackSize())" in line_operation_util
        and "requestNetworkItem(root, accessor, itemRequest, itemIndex, availabilityMemo)" in line_operation_util
        and "PUSH_SOURCE_MISSES.increment()" in line_operation_util
        and "PUSH_SOURCE_MISS_SKIPS.increment()" in line_operation_util
        and "PUSH_REQUEST_REUSES.increment()" in line_operation_util
        and "createPushAvailabilityMemo(templates.length, true)" in abstract_transfer
        and "createPushAvailabilityMemo(templates.length, false)" in abstract_transfer
        and "if (config.maxDistance <= 1)" in abstract_transfer
        and "config.maxTargetsPerTick == 1" in abstract_transfer
        and "ItemStack @NotNull [] templates" in line_operation_util
        and "for (int i = 0; i < templates.length; i++)" in line_operation_util,
        "line-transfer push passes must memo source misses, reuse requests and keep array-backed templates")
require("Line transfer push memo: source misses=" in doctor
        and "getPushSourceMissCount()" in doctor
        and "getPushSourceMissSkipCount()" in doctor
        and "getPushRequestReuseCount()" in doctor,
        "Networks Doctor line-transfer push-memo telemetry is missing")
require("historyLookupKey(accessor)" in network_root
        and "location.getX() == location.getBlockX()" in network_root
        and "return normalizeHistoryLocation(location)" in network_root,
        "canonical transport limiter lookups must avoid unnecessary Location clones")
require("persistentAccessHistory.get(historyLookupKey(location))" in network_root
        and "persistentAccessHistory.remove(historyLookupKey(location))" in network_root
        and "locations.computeIfPresent(\n                historyLookupKey(accessLocation)" in network_root
        and "observingAccessHistory.get(historyLookupKey(location))" in network_root
        and "observingAccessHistory.remove(historyLookupKey(location))" in network_root
        and "computeIfAbsent(normalizeHistoryLocation(location)" in network_root,
        "persistent/observing history reads must reuse canonical keys while insertions keep owned keys")
require(network_root.count("List<Location> misses = null;") >= 2
        and network_root.count("if (misses == null)") >= 5
        and "List<Location> misses = new ArrayList<>();" not in network_root,
        "transport access-history miss lists must allocate lazily")
require(network_root.count("for (Location crafterLocation : crafters)") >= 2
        and network_root.count("for (Location cellLocation : cells)") >= 3
        and network_root.count("for (Location greedyLocation : advancedGreedyBlocks)") >= 3
        and network_root.count("for (Location greedyLocation : greedyBlocks)") >= 3
        and "BlockMenu blockMenu = StorageCacheUtils.getMenu(crafterLocation)" in network_root
        and "BlockMenu blockMenu = StorageCacheUtils.getMenu(cellLocation)" in network_root,
        "NetworkRoot hot contains/withdraw paths must iterate topology locations without temporary menu sets")
require("(ItemUseHandler) this::onControllerItemUse" in network_controller
        and "wouldMergeControllers(target)" in network_controller
        and "event.cancel()" in network_controller,
        "Network Controller conflicts are not rejected before BlockPlaceEvent")
require("cleanupCancelledPlacement" in network_object
        and "getBlockDataController().removeBlock(location)" in network_object
        and "if (event.isCancelled())" in network_object,
        "late cancelled Networks placements can leave ghost Slimefun block data")
require("(BlockUseHandler) this::onControllerUse" in network_controller
        and "Network topology is still initializing." in network_controller
        and "Open a Network Monitor for machine totals" in network_controller,
        "Network Controller empty-hand status interaction is missing")
require("root.getNodeLocations()" in network_monitor
        and "Total connected:" in network_monitor
        and "Active:" in network_monitor
        and "Inactive:" in network_monitor,
        "Network Monitor grouped topology counts are missing")
require("renderGroupDetails" in network_monitor
        and "Click to view each connected node." in network_monitor
        and "World:" in network_monitor
        and "Location:" in network_monitor
        and "Slimefun ID:" in network_monitor,
        "Network Monitor individual-node drill-down is missing")
require("enum NodeHealth" in network_monitor
        and "CHUNK_UNLOADED" in network_monitor
        and "WRONG_ROOT" in network_monitor
        and "BLOCK_DATA_MISSING" in network_monitor
        and "ITEM_ID_MISMATCH" in network_monitor,
        "Network Monitor inactive-reason diagnostics are incomplete")
require("enum NodeFilter" in network_monitor
        and "All / Active / Inactive" in network_monitor,
        "Network Monitor detail filtering is missing")
require("spawnHighlightFrame" in network_monitor
        and "player.spawnParticle" in network_monitor
        and "MAX_VISIBLE_HIGHLIGHT_DISTANCE_SQUARED" in network_monitor,
        "Network Monitor individual-node highlighting is missing")
require("NetworkController.markTopologyDirty(controller)" in network_monitor
        and "Refresh Network" in network_monitor
        and "slimefunTickRate * 2L + 2L" in network_monitor,
        "Network Monitor refresh does not perform controller topology rediscovery")
require("world.isChunkLoaded" in network_monitor
        and "loadChunk" not in network_monitor,
        "Network Monitor inspector must never force-load chunks")
require("protected boolean usesDirectionalGridControls()" in network_directional
        and "if (!usesDirectionalGridControls())" in network_directional,
        "directional machines do not expose the specialized-GUI control hook")
require("protected boolean usesDirectionalGridControls()" in network_monitor
        and "AUTO_CONNECT_SLOT = 37" in network_monitor
        and "Storage Auto-Connect" in network_monitor
        and "No direction setup required." in network_monitor
        and "addDirectionControl" not in network_monitor
        and "Storage Direction" not in network_monitor,
        "Network Monitor GUI must use automatic adjacent-storage discovery without direction controls")
require("12, 13, 14, 15, 16, 17" in network_monitor
        and "27, 28, 29, 30, 31, 32, 33, 34, 35" in network_monitor,
        "Network Monitor topology list does not own all 36 upper slots")
require("depositIntoUnassignedNetworkStorage" not in network_root,
        "unassigned Quantum Storage must not auto-bind from normal network deposits")
require("NetworkQuantumStorage.setItem" not in quantum_network_storage,
        "NetworkStorage deposit path must not auto-assign Quantum Storage item types")
require("public boolean canAccept(@NotNull ItemStack incoming)" in quantum_network_storage
        and "StackUtils.itemsMatch(cache, incoming)" in quantum_network_storage,
        "manually assigned Quantum Storage does not match against the live QuantumCache")
require("World world = dropLocation.getWorld()" in transfer_utils
        and "no loaded world was" in transfer_utils,
        "last-resort transfer rollback can still clear an undropped remainder")
require("commitIntoEmptyDestination" in vanilla_pusher
        and "DestinationCommitResult" in vanilla_pusher
        and "destinationWriter.accept(null)" in vanilla_pusher
        and "actual.getAmount() == expected.getAmount()" in vanilla_pusher
        and "expected.isSimilar(actual)" in vanilla_pusher
        and "snapshot = source.clone()" in vanilla_pusher
        and "snapshot == source || !exactlyMatches(source, snapshot)" in vanilla_pusher
        and "transfer = snapshot.clone()" in vanilla_pusher
        and "transfer == snapshot || !exactlyMatches(snapshot, transfer)" in vanilla_pusher
        and "exactlyMatches(snapshot, current)" in vanilla_pusher
        and "the source was consumed to prevent a duplicate" in vanilla_pusher
        and "furnace.setFuel(transfer)" not in vanilla_pusher
        and "furnace.setSmelting(transfer)" not in vanilla_pusher
        and "brewer.setContents(contents)" not in vanilla_pusher,
        "Vanilla Pusher furnace/brewing commits must use a detached immutable snapshot, verify readback, and roll back before preserving the source")

quantum_get_start = quantum_storage.find("public static ItemStack getItemStack")
quantum_get_end = quantum_storage.find("public void", quantum_get_start + 1)
quantum_get = quantum_storage[quantum_get_start:quantum_get_end if quantum_get_end > quantum_get_start else None]
require(quantum_get_start >= 0, "Quantum Storage extraction method is missing")
require("withdrawItem" in quantum_get and "syncBlock" in quantum_get,
        "Quantum Storage withdrawal persistence calls are missing")
require(quantum_get.find("withdrawItem") < quantum_get.find("syncBlock"),
        "Quantum Storage must withdraw before synchronizing persistent data")
require("Math.max(Math.max(1L, limit), repairedAmount)" in quantum_cache
        and "Math.max(Math.max(1L, newLimit), this.amount)" in quantum_cache,
        "Quantum Cache limit changes can truncate stored contents")
require("temporarily restore the required capacity" in quantum_storage
        and "cache.restoreAmount(notRestored)" in quantum_storage,
        "Quantum Storage output rollback capacity repair is missing")
require("Fire the event before consuming ingredients" in quantum_workbench
        and "recipeStillPresent" in quantum_workbench
        and "InventoryUtil.give(player, outputRemainder)" in quantum_workbench,
        "Quantum Workbench event/output transaction hardening is missing")
require("LinkReservation" in linker_grid and "rollbackLinkReservation" in linker_grid,
        "LogiTech linker item reservation rollback is missing")
require("new ConcurrentHashMap<>()" in linker_grid
        and "computeIfAbsent" in linker_grid
        and 'icon.split(":", 2)' in linker_grid
        and "StorageCacheUtils.setData(location, BS_LINKER_TYPE" in linker_grid,
        "LogiTech linker cache/icon/type hardening is missing")
require("new ConcurrentHashMap<>()" in networks_drawer
        and "ConcurrentHashMap.newKeySet()" in networks_drawer,
        "Networks Drawer runtime caches are not concurrency-safe")
require("final ItemStack cleanSample = ItemStackUtil.getCleanItem(item);" in networks_drawer
        and "ItemStackUtil.getCleanItem(new CustomItemStack(" in networks_drawer
        and "DrawerQuantumDepositReceipt.transfer(" in networks_drawer
        and "DrawerQuantumWithdrawalReceipt.transfer(" in networks_drawer
        and all("updated = ItemStackUtil.getCleanItem(updated);" in read(path) for path in [
            "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/unit/DrawerQuantumDepositReceipt.java",
            "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/unit/DrawerQuantumWithdrawalReceipt.java",
            "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/unit/DrawerMenuTransfer.java",
        ]),
        "Networks Drawer can expose SlimefunItemStack-backed menu items to CraftInventory")
require("supportsVirtualItemTransport" in networks_drawer
        and "insertByItemTransport" in networks_drawer
        and "withdrawByItemTransport" in networks_drawer
        and "restoreByItemTransport" in networks_drawer,
        "Network Cargo Storage Units do not expose the virtual Cargo transport bridge")
require("insertCargoItem0(location, item, false)" in networks_drawer
        and "insertCargoItem0(location, item, true)" in networks_drawer
        and "data.depositItemStack0(location, working, false)" in networks_drawer
        and "data.addStoredItem0(location, working, before, false, true)" in networks_drawer,
        "Network Cargo Storage insert/rollback paths do not preserve lock-aware transactional semantics")
require("isNetworksDrawerMenu(blockMenu)" in line_operation_util
        and line_operation_util.count("isNetworksDrawerMenu(blockMenu)") >= 2
        and "preset.getSlimefunItem() instanceof NetworksDrawer" in line_operation_util
        and "pushDrawerItem(" in line_operation_util
        and "grabDrawerItem(" in line_operation_util
        and "NetworksDrawer.insertCargoItem" in line_operation_util
        and "NetworksDrawer.withdrawCargoItem" in line_operation_util
        and "NetworkTransferUtils.moveStackReferenceIntoNetwork" in line_operation_util,
        "Expansion Cargo transfer machines are not bridged to virtual Network Cargo Storage")
require("LineOperationUtil.isNetworksDrawerMenu(targetMenu)" in whitelisted_grabber
        and "NetworksDrawer.getCargoStoredAmount" in whitelisted_grabber
        and "LineOperationUtil.moveDrawerItemIntoNetwork" in whitelisted_grabber,
        "whitelisted Cargo grabbers are not bridged to virtual Network Cargo Storage")
require("depositItemStack0(accessor, incoming, true)" in network_root,
        "monitor-attached storage must retain intentional no-auto-assign behavior")
require("clearAccessHistory" in network_root
        and "accesses.remove(key)" in network_root
        and "clearAllAccessHistory" in network_root,
        "network reverse-access history cleanup is missing")
require("world.isChunkLoaded" in network_remote
        and "Revalidate after the deferred load callback" in network_remote
        and "isGrid(currentItem)" in network_remote,
        "Network Remote stale-grid/chunk revalidation is missing")

require("SupportedCraftingTableRecipes.findRecipe" in smart_crafting,
        "Smart Crafting Grid exact recipe binding is missing")
require("restoreFetchedItems(root, menu, player, got)" in smart_crafting,
        "Smart Crafting Grid ingredient rollback is missing")
require("root.addItemStack(crafted)" not in smart_crafting,
        "Smart Crafting Grid failed-fetch output duplication path remains")
require("size() >= THRESHOLD" in smart_crafting,
        "Smart Crafting Grid entity threshold comparison is reversed")
require("findRecipe" in recipe_registry and "Math.max(input.length, recipe.length)" in recipe_registry,
        "exact full-matrix recipe matching is missing")
require("GridCraftingCommitGuard.consumeVerified" in crafting_grid
        and "GridCraftingCommitGuard.verifyExactOutputAddition" in crafting_grid
        and "if (!hasExactIngredients(menu, consumptionRecipe))" in crafting_grid
        and "rollbackNetworkWithdrawal" not in crafting_grid,
        "classic Crafting Grid verified ingredient/output transaction is missing")
require("Consume the complete exact matrix before adding the result" in crafting_grid_new,
        "new Crafting Grid atomic multi-craft path is missing")
require("returnItems(root, fetcheds, blockMenu)" in auto_crafter,
        "Auto Crafter ingredient rollback is missing")
require("instance.getItemStack()" in auto_crafter,
        "Auto Crafter output is not bound to its blueprint instance")
require("canBlueprintStack() ? Math.max(1, blueprint.getAmount()) : 1" in auto_crafter
        and "AutoCrafterBatchPlanner.calculateSafeBatchSize" in auto_crafter
        and "remainingRoom / outputPerCraft" in auto_crafter_batch_planner,
        "Advanced Auto Crafter stacked-blueprint batch sizing is missing")
require("Stack identical encoded blueprints to set batch size." in locale_text
        and "Shift-click: Encode up to 64 identical blueprints." in locale_text,
        "Advanced Auto Crafter/Encoder batch guidance is missing")

items_config = config.get("items", {})
expected_line_budgets = {
    "NTW_EXPANSION_LINE_TRANSFER": 8,
    "NTW_EXPANSION_LINE_TRANSFER_GRABBER": 12,
    "NTW_EXPANSION_LINE_TRANSFER_PLUS": 8,
    "NTW_EXPANSION_LINE_TRANSFER_PLUS_GRABBER": 12,
    "NTW_EXPANSION_ADVANCED_LINE_TRANSFER": 8,
    "NTW_EXPANSION_ADVANCED_LINE_TRANSFER_GRABBER": 12,
    "NTW_EXPANSION_ADVANCED_LINE_TRANSFER_PLUS": 8,
    "NTW_EXPANSION_ADVANCED_LINE_TRANSFER_PLUS_GRABBER": 12,
}
for item_id, expected_budget in expected_line_budgets.items():
    require(items_config.get(item_id, {}).get("max-targets-per-tick") == expected_budget,
            f"line-transfer target budget drifted for {item_id}")

# Doctor integration.
require("class NetworksDoctor" in doctor, "Networks Doctor scanner is missing")
require("runAutomaticRepair" in doctor and "automaticNodeCursor" in doctor
        and "Math.floorMod(automaticNodeCursor" in doctor,
        "bounded rotating automatic Doctor scan is missing")
require("isChunkLoaded" in doctor and "loadChunk" not in doctor, "Networks Doctor must not force-load chunks")
require("NetworkQuantumStorage.getCaches()" in doctor and "Stale quantum cache" in doctor,
        "Networks Doctor quantum-storage scan/repair is missing")
require("Proxy.newProxyInstance" in doctor_bridge, "reflective Legacy Doctor bridge is missing")
require("io.github.thebusybiscuit.slimefun4.api.diagnostics.AddonDoctor" in doctor_bridge,
        "Legacy Addon Doctor class name is missing")
doctor_api_package = "io.github.thebusybiscuit.slimefun4.api.diagnostics"
for path in (ROOT / "src/main/java").rglob("*.java"):
    text = path.read_text(encoding="utf-8")
    if doctor_api_package not in text:
        continue
    require(path.name in {"LegacyDoctorBridge.java", "RuntimeCompatibility.java"},
            f"Legacy-only Doctor API is referenced outside the bridge/fingerprint: {path.relative_to(ROOT)}")
    if path.name == "RuntimeCompatibility.java":
        require("import " + doctor_api_package not in text,
                "RuntimeCompatibility must use only a non-linking Legacy marker string")

# Lifecycle, optional integration, and unload/reload stability.
require("failStartup" in networks_java and "startupStage" in networks_java,
        "staged fail-safe startup handling is missing")
require("SupportedPluginManager.shutdown()" in networks_java
        and "LocalizationService.clearRuntimeCache()" in networks_java,
        "shutdown singleton/cache reset is missing")
require("runAutomaticRepair(doctorBudget)" in networks_java,
        "automatic Doctor task is not using the bounded scan budget")
require("disableOptionalIntegration" in supported_plugins
        and "initializeDeferredApis" in supported_plugins
        and "runTaskLater" in supported_plugins,
        "fail-soft deferred optional integration initialization is missing")
require("WildStackerAPI.getItemAmount" in supported_plugins
        and supported_plugins.find("WildStackerAPI.getItemAmount") < supported_plugins.find("roseApi.getStackedItem"),
        "WildStacker-first stack ownership policy is missing")
require("setVanillaItemAmount" in supported_plugins
        and "item.setItemStack(stack)" in supported_plugins
        and "item.remove()" in supported_plugins,
        "vanilla item-entity stack commit fallback is missing")
require('com.balugaq.jeg.api.objects.events.GuideEvents' in supported_plugins,
        "JustEnoughGuide API marker validation is missing")
require('isEnabled("InfinityExpansion2")' in supported_plugins
        and 'new InfinityExpansion2Integration(ie2)' in supported_plugins
        and 'getInfinityExpansion2Integration' in supported_plugins
        and 'InfinityExpansion2=not-installed' not in supported_plugins
        and '"=not-installed"' in supported_plugins
        and '"=incompatible"' in supported_plugins
        and '"=failed"' in supported_plugins,
        "InfinityExpansion2 initialization or detailed Doctor integration states are missing")
require('net.guizhanss.infinityexpansion2.implementation.items.storage.StorageUnit' in ie2_integration,
        "InfinityExpansion2 StorageUnit diagnostic marker is missing")
require('net.guizhanss.infinityexpansion2.InfinityExpansion2' not in supported_plugins
        and 'net.guizhanss.infinityexpansion2.InfinityExpansion2' not in ie2_integration,
        "InfinityExpansion2 must not be gated by one exact plugin main class")
require('import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;' not in ie2_integration
        and 'import io.github.thebusybiscuit.slimefun4.api.Slimefun;' not in ie2_integration
        and 'getAllSlimefunItems' not in ie2_integration,
        "InfinityExpansion2 runtime discovery must not depend on a startup Slimefun registry scan")
require('lazy-runtime-discovery' in ie2_integration
        and 'looksLikeStorageCandidate' in ie2_integration
        and 'createStorageAccessors(itemClass)' in ie2_integration
        and 'hasResolvedStorageClass' in supported_plugins
        and 'first IE2 Storage Unit encountered' in supported_plugins,
        "InfinityExpansion2 lazy item-instance discovery is missing")
require('getCaches' in ie2_integration
        and 'getCapacity' in ie2_integration
        and 'getInputSlots' in ie2_integration
        and 'getOutputSlots' in ie2_integration
        and 'persistedSnapshot' in ie2_integration
        and 'stored_amount' in ie2_integration
        and 'createPositionKeyFactory' in ie2_integration
        and 'new BlockPosition(' not in ie2_integration
        and 'import io.github.thebusybiscuit.slimefun4.libraries.dough.blocks.BlockPosition' not in ie2_integration,
        "InfinityExpansion2 cache/persistence fallback is missing or directly links a core-specific BlockPosition")
require('pluginClassLoader.loadClass' not in ie2_integration
        and 'Class.forName(' not in ie2_integration
        and 'resolveStorageUnitClass' not in ie2_integration,
        "InfinityExpansion2 must not load its storage implementation by class name during startup")
require('BlockMenuUtil.pushItem' in ie2_barrel
        and 'BlockMenuUtil.consumeItem' in ie2_barrel
        and 'integration.isStorageUnitItem(incoming)' in ie2_barrel,
        "InfinityExpansion2 safe slot-based deposit/withdrawal adapter is missing")
require('BarrelType.INFINITY_2' in ie2_barrel and 'INFINITY_2' in barrel_type,
        "InfinityExpansion2 barrel identity type is missing")
require('canAccept' in barrel_identity
        and network_root.count('barrelIdentity.canAccept(incoming)') >= 3,
        "empty or matching external storage acceptance bridge is missing")
require('findOptionalStorageBarrel(barrelLocation, item, includeEmpty)' in network_root
        and 'getBarrel(testLocation, true)' in network_root,
        "optional storage adapters are not included in network discovery and input routing")
require('net.guizhanss.infinityexpansion2.' not in build,
        "InfinityExpansion2 must remain reflection-only and must not become a bundled/compile dependency")
require("ConcurrentHashMap" in localization_service and "clearRuntimeCache" in localization_service,
        "thread-safe localization cache lifecycle is missing")
require("try (InputStream resource" in localization_service
        and localization_service.find("langMap.put") < localization_service.find("languages.add", localization_service.find("langMap.put")),
        "language resources are not safely loaded before registration")
require("PENDING_FIRST_TICK_LOCATIONS" in network_object
        and "PENDING_FIRST_TICK_LOCATIONS.clear()" in network_object
        and "firstTickLocations" not in network_object
        and "world.isChunkLoaded" in network_object,
        "chunk-lifecycle first-tick location cleanup is missing")
require("resetRuntimeState" in doctor
        and networks_java.count("NetworksDoctor.resetRuntimeState()") >= 2,
        "Doctor rotating cursor lifecycle reset is missing")
require("FORBIDDEN_PREFIXES" in universal_verifier
        and "io/github/thebusybiscuit/slimefun4/" in universal_verifier
        and "com/bgsoftware/wildstacker/" in universal_verifier,
        "universal JAR bundled-class guard is missing")

# 1.0 Legacy release safety foundation.
require('version = "2.1.112-Legacy-1.0"' in build,
        "1.0 Legacy project version is missing")
require(config.get("config-version") == "2.1.112-legacy-1.1",
        "Networks config performance-migration version is missing")
require('LEGACY_CONFIG_VERSION_1_0 = "2.1.112-legacy-1.0"' in config_manager
        and 'LEGACY_CONFIG_VERSION_1_1 = "2.1.112-legacy-1.1"' in config_manager
        and "migrateStockPerformanceDefaults(existingConfig)" in config_manager
        and config_manager.count("migrateStockInt(existingConfig") == 4
        and "oldStockValue" in config_manager
        and "newStockValue" in config_manager,
        "stock line-transfer budget migration is missing")
require(config.get("database", {}).get("integrity-check") is True
        and config.get("database", {}).get("recovery-journal") is True
        and config.get("database", {}).get("startup-backups", {}).get("enabled") is True,
        "1.0 Legacy database safety defaults are missing")
require("PRAGMA quick_check" in data_source
        and "DatabaseBackupManager.createStartupBackup" in data_source
        and "applyAmountChangesTransaction" in data_source
        and "runtimeTransaction.execute(connection, () -> writeAmountChanges(changes));" in data_source
        and "connection.commit();" in drawer_runtime_transaction
        and "connection.rollback();" in drawer_runtime_transaction
        and "quarantine(cause);" in drawer_runtime_transaction
        and "runtimeTransaction::quarantine" in data_source
        and "quarantine.accept(primary);" in drawer_template_persistence
        and "runtimeTransaction.requireIdle(connection).prepareStatement(sql)" in data_source
        and data_source.count("runtimeTransaction.requireIdle(connection).prepareStatement(sql)") == 5
        and "quarantine(cause);" in drawer_runtime_transaction
        and "if (isQuarantined())" in drawer_runtime_transaction,
        "transactional drawer persistence, integrity checking, or startup backup is missing")
# Five direct runtime statements still require idle admission. The sixth path,
# metadata mutation, now owns a verified transaction rather than a direct SQL update.
metadata_dispatch = data_source.split("void updateContainer(", 1)[-1].split("\n    void addStoredItem(", 1)[0]
metadata_transaction = drawer_runtime_transaction.split("void updateContainerMetadata(", 1)[-1].split("\n    void execute(", 1)[0]
require("DrawerRuntimeTransaction.requireMetadataColumn(key);" in metadata_dispatch
        and "runtimeTransaction.updateContainerMetadata(connection, id, key, value);" in metadata_dispatch
        and ".prepareStatement(" not in metadata_dispatch
        and "execute(connection, () -> {" in metadata_transaction
        and '"main." + DataTables.CONTAINER' in metadata_transaction
        and "statement.executeUpdate() != 1" in metadata_transaction
        and "SELECT " in metadata_transaction
        and "!rows.next() || !value.equals(rows.getString(1)) || rows.next()" in metadata_transaction
        and "quarantine(cause);" in metadata_transaction
        and "void execute(Connection connection, DrawerStartupTransaction.Work work) throws SQLException {\n"
            "        requireIdle(connection);" in drawer_runtime_transaction,
        "verified drawer metadata transaction or quarantine admission is missing")
require("CargoStorageUnits.recovery.tsv" in recovery_journal
        and "ATOMIC_MOVE" in recovery_journal
        and "channel.force(true)" in recovery_journal
        and "directory.force(true)" in recovery_journal
        and "removeCommitted" in recovery_journal
        and "absolute amount" in recovery_journal,
        "durable idempotent drawer recovery journal is missing")
require("replayRecoveryJournal" in data_storage
        and "checkpointPendingChangesForShutdown" in data_storage
        and "SAVE_IN_FLIGHT" in data_storage
        and "DrawerRecoveryJournal.merge" in data_storage
        and "applyAmountChanges" in data_storage,
        "serialized delayed drawer save/recovery flow is missing")
require("QueueSnapshot" in query_queue
        and "LongAdder" in query_queue
        and "cancelled" in query_queue
        and "lastFailure" in query_queue,
        "database queue telemetry is missing")
require("implements StorageAdapter" in ie2_integration
        and "StorageAdapterRegistry" in supported_plugins
        and "findOptionalStorageBarrel" in supported_plugins
        and "findOptionalStorageBarrel" in network_root,
        "optional storage adapter foundation is missing")
require("recordDepositCompensation" in transfer_audit
        and "outstandingRollbackItems" in transfer_audit
        and "uncompensatedDepositItems" in transfer_audit
        and "public static int compensateCommittedDeposit" in transfer_utils
        and control_x.count("NetworkTransferUtils.compensateCommittedDeposit") >= 2,
        "transaction compensation telemetry or Control X rollback protection is missing")
require("Transfer safety:" in doctor
        and "Database safety:" in doctor
        and "Storage adapters:" in doctor,
        "1.0 Doctor safety diagnostics are missing")
require("DataStorage.replayRecoveryJournal()" in networks_java
        and networks_java.count("TransferAudit.reset()") >= 2,
        "startup recovery replay or transfer-audit lifecycle reset is missing")
require("Networks-Legacy-2.1.112-1.0.jar" in build_workflow
        and "Networks-Legacy-2.1.112-1.0" in build_workflow
        and "2.1.112-Legacy-1.0" in compatibility_workflow,
        "flat 1.0 Legacy artifact or Legacy and Gugu release gate is missing")

# English locale and item-ID invariants.
require("DisplayNameUtils.getDisplayName(" in java_sources, "Networks-owned item display-name bridge is not in use")
require("DisplayNameUtils.getMaterialName(" in java_sources, "Networks-owned material-name bridge is not in use")
runtime_langs = sorted(p.name for p in (ROOT / "src/main/resources/lang").glob("*.yml"))
require(runtime_langs == ["en-US.yml"], f"unexpected runtime language files: {runtime_langs}")
require(not CJK.search(locale_text), "en-US.yml contains CJK characters")
require("not_enough_items: Not enough items" in locale_text,
        "missing Networks remote/deposit feedback localization")

# Keep every historical ID. This guide-only head is the sole addition to the original catalog.
contributor_id = "NTW_EXPANSION_AUTHOR_WICKIDCOW"
items = locale.get("items") or {}
expected_ids = sorted([*baseline_ids, contributor_id])
require(sorted(items) == expected_ids, "Networks item-ID drift outside the historical catalog and wickidcow head")
require(items.get(contributor_id, {}).get("name") == "Contributor wickidcow",
        "Networks guide must credit wickidcow")
authors = setup_util.split("ExpansionItemsMenus.SUB_MENU_AUTHOR.addTo(", 1)[-1].split(");", 1)[0]
require(re.findall(r"ExpansionItems.AUTHOR_(\w+)\.registerThis\(\)", authors) ==
        ["SEFIRAAT", "YBW0014", "YITOUDAIDAI", "TINALNESS", "WICKIDCOW"],
        "Networks contributor guide must keep the original four entries and append wickidcow")
verify_locale_structure(source_locale, locale)

allowed_cjk = {ROOT / "scripts/localization/zh-CN-source.yml"}
for base in [ROOT / "src", ROOT / ".github", ROOT / "README.md", ROOT / "LEGACY_COMPATIBILITY.md", ROOT / "CHANGELOG.md"]:
    paths = [base] if base.is_file() else list(base.rglob("*"))
    for path in paths:
        if not path.is_file() or path in allowed_cjk:
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except UnicodeDecodeError:
            continue
        if CJK.search(text):
            ERRORS.append(f"player-facing CJK text remains in {path.relative_to(ROOT)}")

if ERRORS:
    print("Networks compatibility verification failed:")
    for error in ERRORS:
        print(" -", error)
    sys.exit(1)

print(
    f"Networks 1.0 Legacy verification passed: {len(items)} item IDs, Legacy build and Gugu compatibility, "
    "Java 21, Paper 1.21.11, transaction safety, persistence recovery, controller hardening, and IE2 storage integration."
)

