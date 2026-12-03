# Release publication guard

Ordinary pushes to the default branch must not overwrite an already-published Networks version.

The build still creates and validates the versioned JAR on every relevant run. Before the publication step, the
workflow checks whether the target `v<version>` release already exists.

- Default-branch push + existing release: skip publication.
- Default-branch push + no release for the version: publish the first canonical asset.
- Explicit workflow dispatch or a version tag: publish only when that release does not exist; existing assets remain unchanged.

This keeps development/integration commits at the current version from silently replacing a public JAR. A new public
runtime build therefore requires an intentional distinct version bump and every exact-source validation gate,
including native restart checks. A manual dispatch or tag never authorizes replacement of a published asset.
