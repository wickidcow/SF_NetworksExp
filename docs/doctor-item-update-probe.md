# Testing server scans and Networks drawer updates

Use this developer fixture in a fresh disposable directory only. It starts three local Paper JVMs with synthetic stock. It never needs a copy of a live world or database.

The standard numeric test still runs `sf doctor rp sync confirm` against its original pinned core. With `--item-update`, the script uses the separate core source pin in `ITEM_UPDATE_CORE` and checks these stages.

1. In normal gameplay mode, `networks doctor items` compares two synthetic loaded quantum caches and three real drawer catalog templates. It must distinguish an old model from a private owner key, preserve both native stacks and long balances, and report the outdated shared template. The scan itself uses synthetic cache entries. Then `sf doctor update scan` reports two chest stacks, one eligible and one protected. Neither may change. The preview must state that it excludes private Networks drawers. Then `sf doctor update auto` updates the 17 eligible copper wires. Eleven wires carrying an extra owner key must retain their exact serialized bytes.
   Once the inventory checks finish, the fixture places a separate tier 11 Quantum Storage. It tests the local console preview with a private item, a changed count and a changed output slot. A fresh confirmation must update only the zero model on 2,147,483,666 stored wires. Replaying the token must fail.

   The fixture also registers a synthetic IE_ENDER_ESSENCE item with the v84 target model in the disposable plugin. Four additional placed machines cover the approved positive alias, a zero model, a changed output after preview and an old model borrowed from the wrong item ID. Only the first two should change. Verify all five machines after restart. This tests the model mapping without a production InfinityExpansion installation.
2. After shutdown the fixture verifies drawer stock and starts Networks in database maintenance mode. Only `sf doctor update networks` can update the private template in this test. It must replace the historic model on one shared wire template, retain the other templates, and preserve the placed and portable balances. The fixture checks a separate backup and the archived receipt against the checkpoint and ledger.
3. An ordinary restart must retain both chest stacks, reopen the drawers, allow matching against the registered item and preserve the ledger and archive. The placed quantum machine must recover the exact registered wire bytes, long count, void setting and independent output stack.

## Running the fixture

Use JDK 25. Build the pinned Slimefun source with its full commit in `SOURCE_COMMIT` and build Networks with that core and the maintained JEG dependency. From the Networks repository, set `CORE`, `NETWORKS` and `PAPER` to the verified JAR paths, `CORE_HEAD` to the full pinned source commit, and `TRIAL` to a new directory path. Check the JAR hashes against the build records. The default Paper test uses 26.3 build 273. To test experimental Paper 26.4 build 64, supply its matching JAR and change the build argument.

```sh
python3 -B scripts/native_drawer_doctor_probe.py --item-update \
  --core "$CORE" --networks "$NETWORKS" --server "$PAPER" --paper-build 26.3-273 \
  --java-home "$JAVA_HOME" --work-dir "$TRIAL" \
  --core-head "$CORE_HEAD" --networks-head "$(git rev-parse HEAD)" \
  --core-sha256 "$(sha256sum "$CORE" | cut -d' ' -f1)" \
  --networks-sha256 "$(sha256sum "$NETWORKS" | cut -d' ' -f1)"
```

Keep `inputs.json`, the three console logs, and both ledger snapshots together. A pass covers the supplied build pair and receipt backend only. It does not establish compatibility for arbitrary addons, offline player data or cross-fork rollback.
