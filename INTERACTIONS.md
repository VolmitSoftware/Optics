# Interacting through an Optics view

[ViewPick](src/main/java/art/arcane/optics/interaction/ViewPick.java) resolves a ray through a single live opening.
[HeldAction](src/main/java/art/arcane/optics/interaction/HeldAction.java) tracks ordered input for one actor.
Both APIs work independently of Minecraft and the renderer. Wormholes is the first host.

The first playable test is to stand in the Overworld, aim through an open portal
at stone in the Nether, and mine it in survival. The outline and cracks should
appear on the stone. Releasing the button should stop mining. Completing the
break should wear the real tool and leave the drop in the Nether. The player
stays in the Overworld throughout.

## Picking a target

The host supplies the eye ray, reach by target kind, visible openings with stable
route IDs and revisions, and a callback to trace a segment in a given world.
The callback uses the host's actual selection shapes and returns a hit, a miss,
or unavailable data. It never loads chunks to answer a hover query.

1. Find the nearest opening on the served side using
   [ApertureDescriptor.crossingFraction](src/main/java/art/arcane/optics/aperture/ApertureDescriptor.java).
   Include visible read-only openings so a farther route cannot win through one.
   Break equal-distance ties by stable route ID.
2. Trace the local segment up to that opening. A nearer hit or a solid hit on
   the rim wins locally. A closed door remains a local door. With no opening
   on the ray, leave normal targeting alone.
3. Map the entry point and look through the view's
   [Similarity](src/main/java/art/arcane/optics/frame/Similarity.java).
   For each target kind, the remaining destination range is
   `max(0, reach - distanceToOpening) * scale`. For example, five blocks of
   reach with two spent reaching a 2× opening leaves six destination blocks.
4. Trace only the destination segment. Preserve the exact hit point, surface
   normal, target handle, transformed look, route ID and revision. Stop at a
   second opening in the first release.

| Result | What the host does |
| --- | --- |
| Local | Let the normal local picker and input handlers run. |
| Remote hit | Show the target in the destination view. Route the permitted action once. |
| Opening with no usable target | Suppress targeting of local blocks and entities behind the opening. Distinguish empty space, read-only views and unavailable data. |

The last case matters when a chunk disappears between aiming and clicking.
Neither a miss nor a rejected remote action should turn into a click on a hidden
local block. Keep untargeted item use separate from block and entity targeting.

Optics can also track a held action by route revision, target identity and action
ID. It reports when that identity changes or disappears. The host decides how
long the action takes and what completing it does.

## Using the API in Wormholes

On Fabric 26.4, install the same Wormholes build on the client and server.
Wormholes includes Optics. Stand within normal reach of an open portal and
aim through it. Hold attack to mine, release to stop, or use the normal
interaction key to place a block, open a chest or interact with an entity.

* `PortalPick` uses Minecraft selection shapes, block faces and entity bounds
  on both sides. The client computes one aim per pick. The renderer uses the
  selected surface for the outline and the server's stage for the cracks.
* `PortalUse` carries a requested target. Peers negotiate `PORTAL_ACTION` for
  ordered attack input and server progress. The server repeats the pick and
  checks the current route, world, reach, permissions and target identity.
* `PortalMining` advances at most once per server tick. It calls the real
  player's game mode for completion. An input gap pauses progress. Releasing,
  changing the tool, losing the target, travelling or timing out clears it.
* Peers negotiate `PORTAL_EFFECTS` to receive a `BlockBroken` event with the
  previous block state after a successful break. While mining, the client
  uses confirmed progress to play material hits and emit chips at the picked
  face. It maps sounds back to the listener and keeps debris in the view.
* `PortalInteractionContext` supplies the destination world and mapped look
  during synchronous callbacks. The player stays registered at the source.
  Mods that consult raw player coordinates may need their own integration.
  Open menus require a valid path to the same target on each server tick.
  A pending column refresh can keep a menu alive only while its column is
  still present and retained. The server includes the remote player in
  opener counts so the lid stays open while the player moves items.

Wormholes currently grants interaction on eligible live travel routes.
The host can supply read-only surfaces to Optics independently of travel.
Mirrors, snapshots, unarmed views and second openings block remote targeting.
Sustained item use and interaction across multiple openings remain future work.

## Verification

The Wormholes Prism fixture compares local and remote stone breaks in
survival, with one cobblestone drop and one point of pickaxe wear. It also
checks hit and break sounds, particle ownership and the chest lid through
ordinary and shift-click item transfers. A new wall blocks the opening and
closes the chest. The fixture also exercises release, a Fabric break veto,
offhand stair placement, an armor stand and five crossings. Unit tests cover
rotated and scaled rays, stale inputs, concurrent mining and tool changes.
