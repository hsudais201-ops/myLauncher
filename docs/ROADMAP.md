# Flame Launcher roadmap

## Stage 1 — Android foundation (current)

- [x] Native Kotlin/Compose app shell.
- [x] Main navigation for all planned product areas.
- [x] SAF game-folder selection and persisted permission.
- [x] Theme preference.
- [x] Storage preflight policy and unit tests.
- [ ] CI build and unit-test verification.

## Stage 2 — Minecraft installation

- [x] Fetch and parse Mojang's official version manifest over HTTPS (catalog browsing only).
- [x] Fetch and validate selected-version main class, client JAR and asset-index metadata.
- [ ] Resolve version inheritance and complete launch metadata.
- [ ] Download client JAR, libraries and assets through SAF.
- [ ] Verify declared sizes and SHA-1 before final promotion.
- [ ] Reuse verified files and deduplicate content-addressed assets.
- [ ] Add low-storage preflight before any staging writes; unknown provider capacity must warn rather than pass.
- [ ] Progress, cancellation and retry.

## Stage 3 — Library and profiles

- [ ] Scan versions, saves, mods, resource packs and screenshots.
- [ ] Create, rename, duplicate, switch and delete isolated profiles.
- [ ] Keep profile-specific game directories and settings.

## Stage 4 — Content management

- [ ] Fabric and Forge installation workflows.
- [ ] Mod enable/disable, import, remove and conflict checks.
- [ ] Resource packs, worlds and skins.
- [ ] Backup and restore safeguards.

## Stage 5 — Java runtime

- [ ] Securely import an extracted runtime into private app storage.
- [ ] Validate release metadata, ABI, ELF format and bounded file layout.
- [ ] Inspect native dependencies and Android API compatibility.
- [ ] Prove JVM loading/execution on target Android devices.
- [ ] Runtime selection and memory settings.

## Stage 6 — Account services

- [ ] Register and configure a Microsoft identity client.
- [ ] Implement supported Microsoft, Xbox Live, XSTS and Minecraft Services authentication.
- [ ] Verify Minecraft ownership/entitlement before online play.
- [ ] Store tokens securely and implement refresh/revocation.

## Stage 7 — Game engine integration

- [ ] Complete license/security review for JVM, renderer and native dependencies.
- [ ] Integrate a supported Android renderer.
- [ ] Implement touch controls and external keyboard/mouse input.
- [ ] Integrate audio and Android activity/process lifecycle.
- [ ] Enable Play only when all readiness gates are satisfied.

## Stage 8 — Validation and release

- [ ] CI debug APK and SHA-256 artifact.
- [ ] Samsung Galaxy S24 Ultra smoke tests.
- [ ] Validate SAF permission persistence and low-storage behavior.
- [ ] Verify runtime, rendering, input, audio, pause/resume and clean shutdown.
- [ ] Measure startup, memory, thermal behavior and long-session stability.
- [ ] Release signing, privacy/security review and release documentation.
