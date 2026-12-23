# Review: Minecraft 26.1.2 (version branch neoforge-26.1.2)

An independent review by a FRESH agent that was given only this version's changes: every file that differs
from the parent branch (neoforge-1.21.11) at their merge-base (`git diff <merge-base>..neoforge-26.1.2`), read against the parent's
file, its STUBS.json and .port/26.1.2/renames.tsv. One row per STUBS.json entry, per `changed` file, per
resource group (`resources`: a directory with the digest of its changed files -- an edit makes it a new
row) and for renames.tsv (`renames`, with its digest); the files the rename rows alone made, the build
settings tools/fork-branches.py derives and added helper classes need no row; a file deleted here is a `deleted`
row unless drops.txt or a mixin_remove key accounts for it. Verdict `ok` (the change keeps
the behaviour, or the difference is right and the note says why) or `not-ok`. A hook item of the behaviour
inventory is accounted for only by a row whose note names its id, or by an `item` row for the id; a
reviewer may add `missing` (a file that should exist) and `shared` (a shared helper) rows. `reviewer` names
the reviewing agent, distinct from the fixer; `commit` is the commit reviewed (`git rev-parse --short HEAD`).
tools/fork-port.py adds a `?` row for every item it finds unreviewed; it never changes a verdict.

- reviewer: fresh agent (job ModdyTheWishWatch@26.1.2_review, keep-current round of 2026-12-22, session_01Cvm3m21hv1xnqT5WFjtYEg), not the fixer. Change since 5dab2310: the cascade of neoforge-1.21.11 at 5f0eab99 (1ba8a2a4) and its records (fe6f329e). Re-checked file by file: of the rows already here, only event/VortexGameTest.java's port lines moved, and only by indentation of their context (same three getTags()->entityTags() lines, still ok); every other row's port delta against the parent is byte-identical to the one reviewed at 5dab2310, so it holds. check-done added 3 `?` rows (TakeMeToCaveGameTest, NoClickRide, PetBehavioursGameTest), filled ok below; no new resources or item rows, the 6 item rows hold. Outside the rows (not a reviewer's to fix): REMERGE.json still holds the inherited PlayerFirstPositionMixin entry (aa1853eb5d77), though 26.1.2's file is identical to neoforge-1.21.11's (the 1.21.10 HEAD injection, 0dfea0b4) -- clear it; no green Gate C recorded; INVENTORY-CHECK.json not committed; TEST-ITEMS.md not generated; parent 1.21.11 not done. Earlier rows by the earlier reviewers
- date: 2026-12-23
- commit: fe6f329e

| kind | file | verdict | note |
|---|---|---|---|
| changed | build.gradle | ok | mcDefault and the versions-file comment moved to 26.1.2 only. |
| changed | corpus/apprentice/content-index.json | ok | adds 26.1's golden_dandelion and potted_golden_dandelion ids; nothing removed. Re-check at bced3f5d: the parent's 08ce15be refresh (1.21.11 spawn eggs) came in by merge; the diff against the parent is still only the golden_dandelion lines. Still ok. |
| changed | src/main/java/com/moddingfromamod/agent/HeadlessWishProbe.java | ok | only 26.1 API renames: ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/StoppedWishPlacesNothingGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/AggroBehaviourGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/ChangeDropsTool.java | ok | LiveLootModifiers reads LootModifierManager via managers().getListener(NeoForgeReloadListeners.LOOT_MODIFIERS_KEY) and getSortedModifiers/getId (checked in the 26.1.2.130 universal jar) instead of reflection; still loud when absent. Native, comment says why. |
| changed | src/main/java/com/moddingfromamod/agent/tools/LookAroundTool.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/MakeItemTool.java | ok | getComponentsPatch().get->getPatch only; same lookup. (The precompiled food loss is recorded on the ready-mades row.) |
| changed | src/main/java/com/moddingfromamod/agent/tools/ModifyMobTool.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/PhotographTool.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/RemoveCreatureTool.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/RemoveItemTool.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/WorldTags.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/builder/AutoSpotsGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/builder/BuildSpotsGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/builder/RemoveGuardrailsGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/compat/ModelData.java | ok | getComponentsPatch().get->getPatch; same read. |
| changed | src/main/java/com/moddingfromamod/compat/SavedDataTypes.java | ok | re-check at dd8f5a7: KI-9 fixed by 6e7d86b. The store factory (NeoForge 26.1 SavedDataType.Factory, given the storage's ServerLevel) runs only when no 26.1 file exists; it then reads the 1.21.x file of the same dimension (LegacySavedDataPath: data/, DIM-1/data/, DIM1/data/, dimensions/<ns>/<path>/data/ + the old moddingfromamod_x id, as neoforge-1.21.11 wrote it) with the store's own load from root "data", marks it dirty, logs, and starts fresh on a read error. Checked against 26.1.2: ServerChunkCache keeps a level's storage at dimensions/<ns>/<dim>/data, and DimensionStorageFileFix/RemoveObsoleteFilesFileFix move or delete only vanilla's named files and delete DIM-1/DIM1 only when empty, so the old files stay where this reads them. LegacySavedDataPathTest 2/2; SavedDataPathGameTest batch (2 tests) passed with the probe read from data/moddingfromamod_legacy_probe_*.dat. Re-check at cc8321b4: only the javadoc's ledger id moved, KI-9 -> KI-42 (cc8321b4, comments only). Still ok. |
| changed | src/main/java/com/moddingfromamod/compat/Target.java | ok | MINECRAFT constant and its doc now 26.1.2. |
| changed | src/main/java/com/moddingfromamod/config/MagicianSetup.java | ok | action-bar progress: displayClientMessage(...,true)->sendOverlayMessage, same packet. |
| changed | src/main/java/com/moddingfromamod/datapack/AddDropModifier.java | ok | 26.1 LootModifier takes a priority; codecStart already yields (conditions, priority), so the constructor passes it through. No behaviour change. |
| changed | src/main/java/com/moddingfromamod/datapack/ItemPropertiesGameTest.java | ok | ItemParser returns ItemInput; createItemStack(1) builds the same stack the two-step did. |
| changed | src/main/java/com/moddingfromamod/datapack/ItemYieldGameTest.java | ok | ItemParser returns ItemInput; createItemStack(1), same stack. |
| changed | src/main/java/com/moddingfromamod/datapack/NewClassBehaviourGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/datapack/QuarantineGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/datapack/TurnIntoGameTest.java | ok | Recipe.assemble lost its registry argument; same result read. |
| changed | src/main/java/com/moddingfromamod/datapack/VictimTagInstallGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/entity/WishMobEntity.java | ok | ServerBossEvent takes a UUID: a fresh random one, as vanilla bosses do. |
| changed | src/main/java/com/moddingfromamod/entity/WishMobIdentityGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/EventDirector.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/EventMotionGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/VortexGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/catching/BlockHits.java | ok | only 26.1 API renames: level.random->getRandom(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/catching/Effects.java | ok | only 26.1 API renames: level.random->getRandom(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/design/EventDesigns.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/design/EventToolGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/event/design/EventWhenGameTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. Re-check at 0494c913: the port lines are unchanged; only their context moved with the authors' new line (cascade decision 36ee8dfa/e98da29a). |
| changed | src/main/java/com/moddingfromamod/event/motion/VortexMotion.java | ok | only 26.1 API renames: #dirt->#substrate_overworld (same ten blocks); Transformation record accessors. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/ClientHarness.java | ok | getToUpload() gone in 26.1 (commented; compile queue is the remaining idle signal); LevelSettings takes DifficultySettings and no GameRules - the old ClientWorlds.rules() was the defaults anyway, so nothing lost (rules() is now unused, a harmless test-harness leftover). |
| changed | src/main/java/com/moddingfromamod/gatec/ItemModelProbe.java | ok | pickParticleIcon->pickParticleMaterial().sprite(); same sprite name. |
| changed | src/main/java/com/moddingfromamod/gatec/RigDriftMeter.java | ok | only 26.1 API renames: getTags()->entityTags(); Transformation record accessors. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaClipsClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaDeathClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaHairClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaLegsClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaLightClientTest.java | ok | ChunkPos.asLong->pack; same key. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaLocomotionClientTest.java | ok | only 26.1 API renames: getTags()->entityTags(); day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaPitchClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaStageClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaStateClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaTwoClientTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/VanillaWishClientTest.java | ok | only 26.1 API renames: getTags()->entityTags(); day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/WishDriver.java | ok | CharacterEvent lost its modifiers argument (was 0); same typed char. |
| changed | src/main/java/com/moddingfromamod/item/CallPets.java | ok | only 26.1 API renames: getTags()->entityTags(); displayClientMessage(...,true)->sendOverlayMessage. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/CustomCatch.java | ok | only 26.1 API renames: level.random->getRandom(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/GoHome.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/Grapple.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/Locate.java | ok | generateStructures read from getWorldGenSettings().options() (moved off WorldData); same flag. |
| changed | src/main/java/com/moddingfromamod/item/LocateGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/MagicBlockGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. Re-check at 0494c913: the authors' new markers()/anchorsLeft() lambdas take the same getTags()->entityTags() rename (2e974791); nothing else differs. |
| changed | src/main/java/com/moddingfromamod/item/MineArea.java | ok | re-check at dd8f5a7: aa58862 removed the unused BlockEvent import; nothing else in the file names BlockEvent (onBreak takes the fully named BreakBlockEvent), hook unchanged. |
| changed | src/main/java/com/moddingfromamod/item/ModItems.java | ok | registerItem takes a Properties supplier in NeoForge 26.1; same properties. |
| changed | src/main/java/com/moddingfromamod/item/OffhandClickMatrixGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/OffhandMatrix.java | ok | BundleContents holds ItemStackTemplate; counts read via count(); same fixtures. |
| changed | src/main/java/com/moddingfromamod/item/OnBlockShapeGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/OnShotShapeGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/PutAtGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/ReflectProjectiles.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/Reveal.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/RevealGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/StrongerWhen.java | ok | day time via mv.DayTime; rain/thunder from getWeatherData() (moved off LevelData). Reads p.level() where the local l is the same level - style only. |
| changed | src/main/java/com/moddingfromamod/item/StrongerWhenGameTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. Re-check at 0494c913: the authors' TestIds.id name and flake-hygiene markers are carried (2e974791, add2e505); the port lines are still only mv.DayTime. One cosmetic leftover: the TestIds import sits after MockPlayerNetwork where the parent has it first (a merge side kept), behaviour-neutral. |
| changed | src/main/java/com/moddingfromamod/item/Tidy.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/Trail.java | ok | only 26.1 API renames: level.random->getRandom(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/VanillaCarrierAbilityGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/VanillaCarrierBehaviourGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/WishBoltGuard.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/WishItemGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/WishShapeEvents.java | ok | re-check at dd8f5a7: ee14d58 removed the unused BlockEvent import; the remaining BlockEvent text is the fully named BreakBlockEvent and LivingShieldBlockEvent, hooks unchanged. |
| changed | src/main/java/com/moddingfromamod/lite/LiteProbe.java | ok | sendOverlayMessage replaces displayClientMessage(..,true); the census label follows it. |
| changed | src/main/java/com/moddingfromamod/lite/StockAtomStage.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/lite/StockHairStage.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/lite/StockHotbarProbe.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/lite/StockWalkStage.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/lite/WatchPinStage.java | ok | BundleContents of ItemStackTemplate; same counts. |
| changed | src/main/java/com/moddingfromamod/mixin/BatRideMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/CarrierGlowFlagMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/EntityLookupIndexMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/ProxyProjectileMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/RigBundleBroadcastMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/RigMoveRotationMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/RigTrackerCadenceMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mixin/RigWalkAnimationMixin.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/Creatures.java | ok | Entity::getTags->Entity::entityTags; same set. |
| changed | src/main/java/com/moddingfromamod/mob/MobIdentityGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/RealMobBehaviours.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/RealMobBehavioursGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/RideSeat.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/SpawnPerfProbe.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/SummonSetupGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/WishMobLimit.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/paint/ModPaint.java | ok | block properties passed as a supplier (ModPaint::panelProperties) as 26.1 registration wants. |
| changed | src/main/java/com/moddingfromamod/place/PlaceCheck.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/rules/WorldRules.java | ok | EntityType.is(TagKey) gone; builtInRegistryHolder().is(tag), same test; plus getTags->entityTags. |
| changed | src/main/java/com/moddingfromamod/rules/WorldRulesGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/selector/SelectorIndexGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/test/contract/ContractWorldGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/test/contract/WishedVanillaMobLimitsGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/BehaviourExercise.java | ok | only 26.1 API renames: getTags()->entityTags(); day time/weather through mv.DayTime (26.1 world clock, server weather); interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/FilmOnlooker.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/MockPlayerNetwork.java | ok | only 26.1 API renames: ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/PlotChild.java | ok | only 26.1 API renames: ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/RigProbe.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/StarterShow.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/TestPlots.java | ok | only 26.1 API renames: ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/testing/gt/GameTestAdapter.java | ok | TestEnvironmentDefinition is generic and TestData/structure info gain a trailing int (0, the default); harness-only. |
| changed | src/main/java/com/moddingfromamod/vanilla/AdoptPerfProbe.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/ArchetypeLifeGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/CarrierState.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/CreatureLife.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/CreatureResolverGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/DisplayRig.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/FlierCarrierLightGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/HisCreatureGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/HitProxies.java | ok | only 26.1 API renames: getTags()->entityTags(); interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/HitProxyCensusGameTest.java | ok | only 26.1 API renames: Transformation record accessors. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/HitProxyGameTest.java | ok | only 26.1 API renames: interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/InstinctGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/ModifyMobReachesTheRigGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/MountLeashAndHornGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/ReshapeInPlaceGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RideAndTriggersGameTest.java | ok | only 26.1 API renames: interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RideFitProbeGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigAbilities.java | ok | only 26.1 API renames: getTags()->entityTags(); level.random->getRandom(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigFitGameTest.java | ok | only 26.1 API renames: ChunkPos is a record (containing, x()/z(), pack); Transformation record accessors. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigForkGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigInstincts.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigPerfProbe.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigPowers.java | ok | only 26.1 API renames: getTags()->entityTags(); ServerBossEvent takes a UUID (fresh random, as vanilla). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigReadout.java | ok | only 26.1 API renames: getTags()->entityTags(); Transformation record accessors. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigReloadGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigRemovalGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigTalk.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigThrowGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigUndoGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/RigVeilService.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/SculptAbilitiesOnRigGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); interactOn through mv.Interact (26.1 hit-location argument, box centre). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/SpawnInPlainSightGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/SpawnTellsTheTruthGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/SpeciesOnRigGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/VanillaRigAnimator.java | ok | only 26.1 API renames: getTags()->entityTags(); day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/VanillaRigBridge.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/VanillaRigBridgeGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/VanillaRigSurvivalGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/WishPreviewGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/vanilla/WishShimmer.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/BuilderAgainGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); ClickType->ContainerInput (renames.tsv). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/ClaimSubjectGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/ClaimWorld.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/CommandGuard.java | ok | new 26.1 root /swing gets its row, DENY with a reason (CommandPolicyGameTest requires a row; deny is the no-row default). |
| changed | src/main/java/com/moddingfromamod/wish/CommandTrialGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/KeptIsNotAPropGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/LiveFit.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/LiveFitWatch.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/LivingMobIsNotAPropGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/PoolProbe.java | ok | only 26.1 API renames: ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/WatchPinGameTest.java | ok | only 26.1 API renames: interactOn through mv.Interact (26.1 hit-location argument, box centre); ClickType->ContainerInput (renames.tsv). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/WishFeedback.java | ok | show(): overlay -> sendOverlayMessage, else sendSystemMessage - the two halves of displayClientMessage(line, overlay), same packets. |
| changed | src/main/java/com/moddingfromamod/wish/WishProgress.java | ok | ServerBossEvent UUID; action bar via sendOverlayMessage; same text. |
| changed | src/main/java/com/moddingfromamod/wish/WishTryGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/WisherSelectorGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/Fx.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/GrandRevealGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/WishOrbs.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderAbilityGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderCreatureAbilityGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderEditGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderEventGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderMaxProbe.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderRuleGameTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. Re-check at 0494c913: the port lines are unchanged; only their context moved with the authors' new line (cascade decisions 78a7d64a). |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderSpikesGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderWorkingBuildsGameTest.java | ok | only 26.1 API renames: #dirt->#substrate_overworld (same ten blocks); level.random->getRandom(); FarmBlock->FarmlandBlock. Behaviour kept. Re-check at 0494c913: the same +/- lines, only their position moved with the authors' change. |
| changed | src/main/java/com/moddingfromamod/world/ClampRuleGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/world/GoalGuide.java | ok | advancement icon is an ItemStackTemplate: item().value(), same id. |
| changed | src/main/java/com/moddingfromamod/world/ReplayWorldRulesGameTest.java | ok | only 26.1 API renames: day time/weather through mv.DayTime (26.1 world clock, server weather). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/world/ScopedPacksGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(); ChunkPos is a record (containing, x()/z(), pack). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/world/SmallBaseCreatureGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/world/Wished.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/world/WorldWishesGameTest.java | ok | only 26.1 API renames: getTags()->entityTags(). Behaviour kept. |
| changed | src/test/java/com/moddingfromamod/datapack/CbScriptCorpusTest.java | ok | adds 26.1.2 data pack format 101, matching the starters' pack.mcmeta. |
| changed | src/test/java/com/moddingfromamod/vanilla/AtomNormalPathTest.java | ok | MatrixUtil.isOrthonormal removed; checkProperty(m, PROPERTY_ORTHONORMAL) is the same predicate, comment says why. |
| changed | src/test/java/com/moddingfromamod/wish/NoQueueLanguageTest.java | ok | also recognises sendOverlayMessage( as a player-facing send - keeps the check covering the new call. |
| changed | src/test/java/com/moddingfromamod/wish/WishFeedbackSaidTest.java | ok | counts sendOverlayMessage too; show() now has two sends, so 3, commented. |
| changed | versions/26.1.2.properties | ok | renamed from 1.21.11.properties; only minecraft/neo/java versions changed (Java 25 is 26.1's); header comment is the authors' inherited text. |
| deleted | versions/1.21.11.properties | ok | the 1.21.11 versions file, renamed to versions/26.1.2.properties (see that row); the build reads the target's file only. |
| renames | .port/26.1.2/renames.tsv @7f67b0429561 | ok | three rows: ClickType->ContainerInput, handleInventoryMouseClick->handleContainerInput, BlockTags.DIRT->SUBSTRATE_OVERWORLD (checked: 26.1.2 #substrate_overworld = #dirt+#mud+#moss_blocks+#grass_blocks = 1.21.11's ten #dirt blocks). getTags->entityTags by hand, noted. |
| resources | src/main/resources/assets/wishpack/items @f8e71cb4c167 | ok | hotbar.json regenerated: one case added (minecraft:golden_dandelion), none removed or changed. |
| resources | src/main/resources/data/moddingfromamod/tags @1b858cd0888b | ok | changeable.json #minecraft:dirt->#minecraft:substrate_overworld, the same ten blocks on 26.1. |
| resources | src/main/resources/precompiled/manifest.json @ee50c00ae586 | ok | fingerprint only, for the re-precompiled ready-mades. |
| resources | src/main/resources/starter-library/datapacks/breath_cone_pet_dragon @b9e48b350192 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/colour_cycle_rainbow_axolotl @fc0ef68e4dff | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/double_jump_boots_jump @4b822cb68f3b | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/lightning_sword_lightning @48a3df51add2 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/lucky_block_outcome_table @8c7e8c89b60c | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/on_land_trex @6173720dfbb9 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/periodic_trex @e29ec902422e | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/slushie_machine_load_and_pour @404121b61b22 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/slushie_plain @375e6fd74268 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/teleport_wand_teleport @0a47286ade55 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/starter-library/datapacks/tiny_cookie_grow @52b7cd6ad208 | ok | zip unpacked and compared: only pack.mcmeta pack_format/supported formats 94->101 (26.1.2); every function file identical. |
| resources | src/main/resources/tools/cbscript.SOURCE @c289d702889d | ok | compiler vendored from java-port-26.1.2 eace6ad (was java-port-1.21.11), as the version wants. |
| item | main:com/moddingfromamod/item/MineArea.java#event:@SubscribeEvent BlockEvent.BreakEvent | ok | accounted: NeoForge 26.1 renamed BlockEvent.BreakEvent to event.level.block.BreakBlockEvent (a BlockEvent, ICancellableEvent, getPlayer/getPos/getState - checked in the universal jar); the @SubscribeEvent onBreak hook is kept on it. |
| item | main:com/moddingfromamod/item/WishShapeEvents.java#event:@SubscribeEvent BlockEvent.BreakEvent | ok | accounted: same rename, BreakEvent -> BreakBlockEvent; @SubscribeEvent onBreak kept on it. |
| item | main:com/moddingfromamod/mixin/RigBundleBroadcastMixin.java#injection:@Inject method=broadcast(Lnet/minecraft/network/protocol/Packet;)V @At(value="HEAD") | ok | accounted: 1.21.10 renamed TrackedEntity.broadcast to sendToTrackingPlayers(Packet) (inherited, unchanged here); 26.1.2 ChunkMap$TrackedEntity still has it and the shadowed entity/seenBy fields (javap), so the HEAD inject still applies. |
| changed | tools/gen-hotbar-badge.py | ok | re-check at dd8f5a7: bb899de reads the version from client-<v>.jar's file name (folder name only for another layout): client-26.1.2.jar -> 26.1.2, client-1.21.11.jar -> 1.21.11; the default --client-jar is build/minecraft/client-<Target.MINECRAFT>.jar, so the field now records the Minecraft version. Nothing else changed. |
| resources | src/main/resources/items/hotbar-badge.json @7ec6784c01c7 | ok | re-check at dd8f5a7: only "minecraft" changed, "minecraft" -> "26.1.2"; flatBlocks (208, golden_dandelion in) and exceptions as reviewed at @51bae6ab528a. Supersedes that row. |
| resources | src/main/resources/precompiled/ready-mades.json.gz @2c10e3509008 | ok | re-check at dd8f5a7: dd8f5a7 re-recorded in game: 152 entries, keys and skeleton sources identical to neoforge-1.21.11's store (152/152), every file identical to it except pack.mcmeta (pack_format 94 -> 101, 152); against the reviewed @0915dd1ced64 the 128 non-food entries are identical and the 24 food entries differ only by minecraft:food={...,can_always_eat:true} (120 occurrences, as on 1.21.11), so #173's give-line half is back and MakeItemTool.alwaysEdibleFood does work on 26.1.2 (the recording ran it). Fingerprint 1c7fc4e3... unchanged and equal to manifest.json's. Supersedes that row. |
| changed | src/main/java/com/moddingfromamod/ModdingFromAModMod.java | ok | 6b97781: ItemBaseRegistry moves from the mod bus (FMLCommonSetupEvent) to NeoForge.EVENT_BUS (DefaultDataComponentsBoundEvent is a game-bus event in 26.1.2.130), the one line commented why; nothing else in the file differs from the parent. Re-check at cc8321b4: no longer differs from the parent: main's own #288 fix (62a3ddd3, ItemBaseRegistry on ServerAboutToStartEvent, NeoForge.EVENT_BUS) replaced 6b97781 through the cascade (77ec4dcf); that event fires after the server's data load, when 26.1 has bound components. Still ok. |
| changed | src/main/java/com/moddingfromamod/datapack/ItemActionAuditGameTest.java | ok | canBeEquippedBy now takes Holder<EntityType<?>>: player.typeHolder() is exactly vanilla's own Equippable.swapWithEquipmentSlot test on 26.1.2 (checked in the patched sources), unused EntityType import dropped. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/ItemBaseRegistry.java | ok | 6b97781: #234's item bases load on DefaultDataComponentsBoundEvent when shouldUpdateStaticData() (checked in the 26.1.2.130 sources: server data load, or a remote client), since 26.1 binds components only then. load() is unchanged and idempotent (ItemBases.setRegistry synchronized, fields volatile), so a /reload or a second world re-reads the same list; every ItemBases reader runs in-world, after the first load. Javadoc says why. Re-check at cc8321b4: now identical to the parent (main 62a3ddd3, #288: load at ServerAboutToStartEvent, after components are bound on 26.x; ItemBaseRegistryGameTest covers it; A/B green at cc8321b4). Still ok. |
| changed | tools/leak-scan.py | ok | ce4b648: a NeoForge 26.x version (<mc>.<build>, e.g. 26.1.2.130) was flagged as a routable IPv4; now skipped when its prefix is a versions/<mc>.properties of this tree. Narrow (only built versions), needed only from 26.x, so version-branch-only is right. leak-scan --tree: 0 findings here. Re-check at cc8321b4: same added lines, only the parent's context moved. Still ok. |
| changed | tools/test-leak-scan.py | ok | ce4b648: the test for the above, one case per versions/*.properties (skips only when there is none; ran here, not skipped). test-leak-scan.py: 20 tests OK (2 skips are the private-list ones, unchanged). Re-check at cc8321b4: same added lines, only context moved. Still ok. |
| changed | src/main/java/com/moddingfromamod/wish/WishThrow.java | ok | 6b68f6d0: only the 26.1 rename Entity.getTags()->entityTags() at the two tag checks (onImpact, onLeave), as renames.tsv's getTags note says (by hand at the compiler's lines). Same TAG test, same behaviour; nothing else differs from the parent. |
| resources | src/main/resources/precompiled/manifest.json @f948f1fae9e3 | ok | only the fingerprint differs from the parent (164 entries both): 26.1.2's own store from its own bundled compiler (464c4110, re-precompiled after the 1.21.8 merge). PrecompiledFingerprintTest passed (2/2) in this checkout's Gate A after cc8321b4, so the store matches this tree's templates and compiler. |
| resources | src/main/resources/precompiled/ready-mades.json.gz @e250a3bf1987 | ok | the store the manifest row above fingerprints (464c4110, ./tools/precompile-ready-mades.sh, 164 skeletons); a version-specific build output, so differing from 1.21.11's is right. Fingerprint current (Gate A green); A/B gates green at cc8321b4 (backlog job). |
| item | main:com/moddingfromamod/wish/WishHotbar.java#event:@SubscribeEvent ItemTossEvent | ok | removed by the authors themselves: main e9717a59 (#320, "wishes follow keepInventory") deleted onToss; main, neoforge-1.21.8, 1.21.10 and 1.21.11 have no such handler either, and 26.1.2's WishHotbar is identical to 1.21.11's. .port/INVENTORY.json (6ca7e235, 2026-11-24) predates #320, so the item is stale, not a port loss. |
| item | main:com/moddingfromamod/wish/WishHotbar.java#event:@SubscribeEvent LivingDeathEvent | ok | removed by the authors in main e9717a59 (#320): onDeath/keep() gave way to the game's own keepInventory rule; absent on main and every lower version branch, so stale inventory (6ca7e235 predates #320), not a port loss. |
| item | main:com/moddingfromamod/wish/WishHotbar.java#event:@SubscribeEvent LivingDropsEvent | ok | removed by the authors in main e9717a59 (#320) with onDeath (a held wish now drops like any item without keepInventory); onClone/giveBack kept for older saves. Absent on main and every lower branch; stale inventory, not a port loss. |
| changed | src/main/java/com/moddingfromamod/content/ContentIndexes.java | ok | SpawnEggItem.byId returns Optional<Holder<Item>> in 26.1.2 (javap, patched 26.1.2.130 jar); isPresent/get().value() gives the same item key, the suffix fallback unchanged. Behaviour kept; style nit: java.util.Optional and net.minecraft.core.Holder spelled in full where the file imports (Item is already imported). |
| changed | src/main/java/com/moddingfromamod/mob/GameBosses.java | ok | EntityType has no is(TagKey) in 26.1.2 (javap); builtInRegistryHolder().is(Tags.EntityTypes.BOSSES) asks the same tag on the same registry entry (what the removed method did). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/agent/tools/TakeMeToLandingGameTest.java | ok | only 26.1 API forms (68a64325): new ChunkPos(BlockPos)->ChunkPos.containing, chunk.x/z->x()/z() (ChunkPos is a record). Same chunk, same forcing. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/gatec/PillarLookClientTest.java | ok | only 26.1 API forms (68a64325): level.setDayTime(6000)->mv.DayTime.set(level, 6000L), the 26.1 world clock helper every other client test here uses. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/item/StockClientStacks.java | ok | 68a64325: bundle/container/use-remainder contents are ItemStackTemplate on 26.1.2 (javap: BundleContents(List<ItemStackTemplate>), itemCopyStream(); ChargedProjectiles.ofNonEmpty(List<ItemStack>), itemCopies(); UseRemainder(ItemStackTemplate)). Reads copy out (create(), allItemsCopyStream), writes convert back via fromNonEmptyStack, empties dropped (a template cannot be empty; vanilla holds none). An emptied use remainder now removes the component instead of storing UseRemainder(EMPTY) -- same effect (nothing left behind); nit (P5): that one decision carries no comment. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/FightOrders.java | ok | only 26.1 API forms (68a64325): getTags()->entityTags() at four tag reads. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/Fighters.java | ok | only 26.1 API forms (68a64325): getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/Whose.java | ok | only 26.1 API forms (68a64325): getTags()->entityTags(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/FightsAfterArrivalGameTest.java | ok | only 26.1 API forms (68a64325): ChunkPos.containing in a failure message; getTags()->entityTags() in diagnostics. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/Handoffs.java | ok | only 26.1 API forms (68a64325): getComponentsPatch().get->getPatch (same Optional-or-null read, as MakeItemTool/ModelData already do here). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/RigAssembly.java | ok | only 26.1 API forms (68a64325): Transformation getTranslation()/getScale()->translation()/scale() (record accessors, as VortexMotion/RigDriftMeter); getTags()->entityTags() in two filters. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/RigAssemblyGameTest.java | ok | only 26.1 API forms (68a64325): ChunkPos.containing, x()/z(). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/TravelRing.java | ok | only 26.1 API forms (68a64325): new ChunkPos(BlockPos)->ChunkPos.containing for the PORTAL ticket; same chunk, radius 3. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wish/reveal/WishCuesGameTest.java | ok | only 26.1 API forms (68a64325): getTags()->entityTags() (loop and a message). Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/BuilderFightsGameTest.java | ok | only 26.1 API forms (68a64325): setDayTime(18_000)->mv.DayTime.set. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/wishbuilder/GuardAndFightEditsGameTest.java | ok | only 26.1 API forms (68a64325): getTags()->entityTags() (two messages, a filter, a helper); onServer(golem::entityTags). Behaviour kept. |
| resources | src/main/resources/precompiled/manifest.json @90c186db4fe2 | ok | fingerprint 80873b02, 166 entries (23e68376): the store below; PrecompiledFingerprintTest green per that commit's job. Supersedes the @f948f1fae9e3 row. |
| resources | src/main/resources/precompiled/ready-mades.json.gz @f99d86bb95d3 | ok | 23e68376 compiled 1.21.11's recorded skeletons with 26.1.2's own compiler because the TrustCue NPE (known, fix carried up separately) crashed recording here. Sound on the evidence, checked here: the 164 entries 26.1.2 already had are byte-identical to its previous in-game-recorded store (164/164, source and files), so for those the result equals a native recording; the 2 new FIGHTS entries differ from 1.21.11's only in pack.mcmeta (pack_format 94->101); keys equal the parent's (166/166); the dd8f5a7 row above already found 26.1.2's own recording gives skeleton sources identical to 1.21.11's. Open, not a defect: precompile step 3 (ReadyMadePrecompileGameTest) has not run on 26.1.2 until the NPE fix arrives. Supersedes the @e250a3bf1987 row. |
| changed | src/main/java/com/moddingfromamod/agent/tools/TakeMeToCaveGameTest.java | ok | only 26.1 API forms: new ChunkPos(BlockPos)->ChunkPos.containing, chunk.x/z->x()/z() (ChunkPos is a record); same far chunk forced and released. Read against neoforge-1.21.11's file at 5f0eab99. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/NoClickRide.java | ok | only 26.1 API rename: getTags()->entityTags() in mayClimbOnByClick; same RIG_TAG test, same rideable/vanilla-mount fallbacks. Read against neoforge-1.21.11's file. Behaviour kept. |
| changed | src/main/java/com/moddingfromamod/mob/PetBehavioursGameTest.java | ok | three child.interactOn(e, hand) -> mv.Interact.on(child, e, hand): 26.1 Player.interactOn takes the hit location; the existing helper clicks the box's middle, as the test's scripted click meant. Assertions unchanged. Read against neoforge-1.21.11's file. Behaviour kept. |
