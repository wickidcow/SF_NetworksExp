# Quantum Storage upgrade probe

Disposable Paper only. This plugin creates blocks, modifies inventories and shuts down the test server. Never install on a production server.

Compile Probe.java against Paper 26.3, Slimefun Legacy 4.1.86 and Networks 1.0.76. Package the compiled probe/Probe.class and supplied plugin.yml at the JAR root. Use an empty flat world called quantum-disposable, bind to 127.0.0.1, use SQLite and keep all players disconnected. Add the probe alongside the two plugins.

1. Boot with -Dprobe=seed on 1.0.76. Require PASS seed.
2. Replace only Networks with the candidate. Boot with -Dprobe=upgrade. Require PASS upgrade.
3. Boot with -Dprobe=verify without resetting data. Require PASS verify.
4. Boot with -Dprobe=stress for 1,000 sequential withdrawal and redeposit cycles. Require PASS stress.
5. Repeat verify and compare the database with the snapshot after step 2.

These are programmatic server operations. Test real player clicks, automation and interrupted transfers separately.
