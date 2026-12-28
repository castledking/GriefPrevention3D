"""Translate native, cancellable events into GP3D decisions."""
from functools import wraps
from time import monotonic

from endstone import Player
from endstone.event import (
    ActorDamageEvent, ActorExplodeEvent, BlockBreakEvent, BlockExplodeEvent, BlockFormEvent, BlockFromToEvent,
    BlockPistonExtendEvent, BlockPistonRetractEvent, BlockPlaceEvent, EventPriority,
    PacketSendEvent, PlayerDeathEvent, PlayerDimensionChangeEvent, PlayerDropItemEvent, PlayerInteractActorEvent,
    PlayerInteractEvent, PlayerItemHeldEvent, event_handler,
)
from endstone.level import Dimension

from .engine import EngineError


def world(dimension):
    # Keep level changes and the three vanilla dimensions separate, including negative Bedrock Y.
    names = {Dimension.Type.OVERWORLD: "overworld", Dimension.Type.NETHER: "nether",
             Dimension.Type.THE_END: "end"}
    if dimension.type not in names:
        raise ValueError("Unmapped Bedrock dimension")
    return "bedrock:" + dimension.level.name.encode().hex() + ":" + names[dimension.type]


def point(loc):
    return loc.block_x, loc.block_y, loc.block_z


def guard(method):
    @event_handler(priority=EventPriority.HIGHEST, ignore_cancelled=True)
    @wraps(method)
    def check(self, event):
        try:
            if not method(self, event):
                event.cancel()
        except EngineError as error:
            event.cancel()
            self.plugin.fail(error)
        except Exception as error:
            event.cancel()
            self.plugin.logger.error(f"Cancelled {method.__name__} because the event could not be verified. {error}")
    return check


CHESTS = {"minecraft:chest", "minecraft:trapped_chest"}
IGNITERS = {"minecraft:flint_and_steel", "minecraft:fire_charge", "minecraft:lava_bucket"}
CONTAINERS = CHESTS | {
    "minecraft:barrel", "minecraft:furnace", "minecraft:lit_furnace", "minecraft:blast_furnace",
    "minecraft:lit_blast_furnace", "minecraft:smoker", "minecraft:lit_smoker", "minecraft:brewing_stand",
    "minecraft:hopper", "minecraft:dispenser", "minecraft:dropper", "minecraft:crafter",
    "minecraft:shulker_box", "minecraft:undyed_shulker_box",
}
AUTOMATION = {"minecraft:hopper", "minecraft:dropper"}
# Bedrock's facing_direction order for container outputs. Hopper intake is always above.
FACES = ((0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0))


def container(kind):
    return kind in CONTAINERS or kind.endswith("_shulker_box")


def transfers(block, offset):
    if block.type not in AUTOMATION:
        return False
    if block.type == "minecraft:hopper" and offset == (0, 1, 0):
        return True
    facing = block.data.block_states.get("facing_direction")
    # If the host omits orientation, check all adjacent inventories conservatively.
    return type(facing) is not int or facing not in range(6) or FACES[facing] == offset


def connected(block, other, offset):
    return transfers(block, offset) or transfers(other, tuple(-n for n in offset))


def automated_chest(block, x, z, chunks):
    for dx, dy, dz in FACES:
        if ((x + dx) >> 4, (z + dz) >> 4) not in chunks:
            return None
        if transfers(block.get_relative(dx, dy, dz), (-dx, -dy, -dz)):
            return True
    return False


def inspect_boundary(dimension, columns, floor, ceiling):
    """Read the proposed surface only. Never load terrain to validate a claim edit."""
    footprint = {tuple(column) for column in columns}
    edges = {(x, z) for x, z in footprint
             if any((x + dx, z + dz) not in footprint for dx, _, dz in FACES[2:])}
    # A full-height claim has no vertical neighbors. On a 2D edit only
    # the perimeter columns can split existing inventory connections.
    ends = set()
    if floor > -64:
        ends.add(floor)
    if ceiling < 319:
        ends.add(ceiling)
    cells = len(edges) * (ceiling - floor + 1) + (len(footprint) - len(edges)) * len(ends)
    if cells > 16384:
        return "large"
    chunks = {(chunk.x, chunk.z) for chunk in dimension.loaded_chunks}
    for x, z in footprint:
        if (x >> 4, z >> 4) not in chunks:
            return "unloaded"
        heights = range(floor, ceiling + 1) if (x, z) in edges else ends
        for y in heights:
            block = dimension.get_block_at(x, y, z)
            if not container(block.type):
                continue
            for offset in FACES:
                dx, dy, dz = offset
                if not -64 <= y + dy <= 319:
                    continue
                if floor <= y + dy <= ceiling and (x + dx, z + dz) in footprint:
                    continue
                if ((x + dx) >> 4, (z + dz) >> 4) not in chunks:
                    return "unloaded"
                other = block.get_relative(*offset)
                if not container(other.type):
                    continue
                if connected(block, other, offset):
                    return "linked"
                # Either half of a double chest can feed a hopper on its own side.
                if not dy and block.type in CHESTS and other.type == block.type:
                    halves = automated_chest(block, x, z, chunks), automated_chest(other, x + dx, z + dz, chunks)
                    if any(halves):
                        return "linked"
                    if None in halves:
                        return "unloaded"
    return "clear"


def item_name(stack):
    return stack.type if isinstance(stack.type, str) else stack.type.id


class Protection:
    def __init__(self, plugin):
        self.plugin = plugin
        self.pending = {}
        self.viewers = {}
        self.denied = {}

    def forget(self, token):
        self.pending.pop(token, None)
        self.viewers.pop(token, None)
        self.denied.pop(token, None)

    @event_handler(priority=EventPriority.MONITOR, ignore_cancelled=True)
    def window(self, event: PacketSendEvent):
        # Bedrock 26.71 ContainerOpen and ContainerClose start with the window ID.
        # Only the server confirms a window. A client close request is not proof of closure.
        if event.packet_id not in (46, 47) or not event.player or not event.payload:
            return
        token = str(event.player.runtime_id)
        window = event.payload[0]
        if event.packet_id == 46:
            origin = self.pending.pop(token, None)
            if origin:
                self.viewers[token] = (window, *origin)
        elif token in self.viewers and self.viewers[token][0] == window:
            self.forget(token)

    def recheck(self):
        if not self.viewers:
            return
        for player in self.plugin.server.online_players:
            token = str(player.runtime_id)
            if token not in self.viewers:
                continue
            _, dimension, pos, neighbors = self.viewers[token]
            allowed = self.plugin.request("use", player, world=dimension, point=pos)["allowed"]
            if neighbors and allowed:
                allowed = self.plugin.request("cross", world=dimension, point=pos, targets=neighbors)["allowed"]
            if not allowed:
                # Endstone 0.11 has no server-side inventory close. A client-only close
                # leaves the server accepting item transfers against the previous menu.
                self.forget(token)
                player.kick("Container access changed. Reconnect to continue playing.")

    def allowed(self, op, loc, player=None, targets=()):
        result = self.plugin.request(op, player, loc, targets=targets)
        if not result["allowed"] and player and result["messages"]:
            token = str(player.runtime_id)
            now = monotonic()
            if now - self.denied.get(token, -1) >= 1:
                self.denied[token] = now
                self.plugin.show(player, result)
        return result["allowed"]

    @staticmethod
    def adjacent_chests(block, kind):
        if kind not in CHESTS:
            return []
        neighbors = []
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            other = block.get_relative(dx, 0, dz)
            if other.type == kind:
                neighbors.append(point(other.location))
        return neighbors

    @classmethod
    def inventory_links(cls, destination, state):
        # Endstone 0.11 has no transfer event. Check either placement order, including
        # a container moved next to an existing hopper by a piston within the same plot.
        if not container(state.type):
            return []
        targets = cls.adjacent_chests(destination, state.type)
        for dx, dy, dz in FACES:
            other = destination.get_relative(dx, dy, dz)
            if not container(other.type):
                continue
            if connected(state, other, (dx, dy, dz)):
                targets.append(point(other.location))
                targets.extend(cls.adjacent_chests(other, other.type))
        return targets

    @guard
    def broken(self, event: BlockBreakEvent):
        return self.allowed("build", event.block.location, event.player)

    @guard
    def placed(self, event: BlockPlaceEvent):
        block = event.block_replaced
        if not self.allowed("build", block.location, event.player):
            return False
        neighbors = self.inventory_links(block, event.block_placed_state)
        return not neighbors or self.allowed("cross", block.location, targets=neighbors)

    @guard
    def interact(self, event: PlayerInteractEvent):
        if not event.has_block:
            return True
        player, block = event.player, event.block
        if str(player.runtime_id) in self.plugin.scrolling:
            action = "apply" if event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK else "cancel"
            self.plugin.scroll(player, action)
            return False
        if event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK:
            return self.allowed("build", block.location, player)
        item = item_name(event.item) if event.has_item and event.item else None
        token = str(player.runtime_id)
        self.pending.pop(token, None)
        if item in ("minecraft:stick", "minecraft:golden_shovel"):
            if item == "minecraft:golden_shovel":
                result = self.plugin.request("shovel", player, block.location)
            elif player.is_sneaking:
                result = self.plugin.request("nearby", player, player.location)
            else:
                result = self.plugin.request("command", player, block.location, label="claim", args=["show"])
            self.plugin.show(player, result)
            if item == "minecraft:golden_shovel":
                self.recheck()
            return False
        kind = block.type
        neighbors = self.adjacent_chests(block, kind)
        if neighbors and not self.allowed("cross", block.location, targets=neighbors):
            return False
        if container(kind):
            if not player.is_sneaking or not item:
                if not self.allowed("use", block.location, player):
                    return False
                self.pending[token] = (world(block.dimension), point(block.location), neighbors)
                return True
        if kind == "minecraft:lever" or kind.endswith(("_button", "_door", "_trapdoor", "_fence_gate")):
            if not player.is_sneaking or not item:
                return self.allowed("access", block.location, player)
        if not self.allowed("build", block.location, player):
            return False
        # A fire lit just outside a claim can burn the other side without a place event.
        if not item:
            return True
        target = block.get_relative(event.block_face)
        return self.allowed("ignite" if item in IGNITERS else "build", target.location, player)

    def _reset_tool(self, player):
        try:
            self.plugin.request("reset", player)
        except EngineError as error:
            self.plugin.fail(error)

    @event_handler
    def death(self, event: PlayerDeathEvent):
        self._reset_tool(event.player)

    @event_handler
    def dimension_change(self, event: PlayerDimensionChangeEvent):
        self._reset_tool(event.player)

    @guard
    def drop(self, event: PlayerDropItemEvent):
        if str(event.player.runtime_id) not in self.plugin.scrolling:
            return True
        self.plugin.scroll(event.player, "cancel")
        return False

    @event_handler(ignore_cancelled=True)
    def held(self, event: PlayerItemHeldEvent):
        try:
            if str(event.player.runtime_id) in self.plugin.scrolling:
                if self.plugin.scroll(event.player, "step", event):
                    event.cancel()
            else:
                self.plugin.request("reset", event.player)
        except EngineError as error:
            event.cancel()
            self.plugin.fail(error)

    @guard
    def entity(self, event: PlayerInteractActorEvent):
        return self.allowed("build", event.actor.location, event.player)

    @guard
    def damage(self, event: ActorDamageEvent):
        victim, source = event.actor, event.damage_source.actor
        if isinstance(victim, Player):
            if not isinstance(source, Player) or source.runtime_id == victim.runtime_id:
                return True
            return self.allowed("pvp", victim.location) and self.allowed("pvp", source.location)
        if isinstance(source, Player):
            return self.allowed("build", victim.location, source)
        if event.damage_source.is_indirect or "explosion" in event.damage_source.type:
            return self.allowed("build", victim.location)
        return True

    @guard
    def flow(self, event: BlockFromToEvent):
        return self.allowed("flow", event.block.location, targets=[point(event.to_block.location)])

    @guard
    def solidify(self, event: BlockFormEvent):
        # LiquidBlockBase::_solidify supplies the lava position but not the changing neighbor.
        # Only water (or blue ice for basalt) beside or above this block can trigger it.
        formed = event.new_state.type
        if formed not in ("minecraft:obsidian", "minecraft:cobblestone", "minecraft:basalt"):
            return True
        sources = ("minecraft:blue_ice",) if formed == "minecraft:basalt" else (
            "minecraft:water", "minecraft:flowing_water")
        target = event.block
        offsets = ((-1, 0, 0), (1, 0, 0), (0, 0, -1), (0, 0, 1), (0, 1, 0))
        neighbors = [target.get_relative(*offset) for offset in offsets]
        candidates = [block for block in neighbors if block.type in sources]
        # Bedrock can hide water behind a waterlogged block. Endstone exposes
        # only the main layer, so check every possible origin when none is visible.
        return all(self.allowed("flow", block.location, targets=[point(target.location)])
                   for block in candidates or neighbors)

    @guard
    def actor_blast(self, event: ActorExplodeEvent):
        return self.allowed("blast", event.location, targets=[point(b.location) for b in event.block_list])

    @guard
    def block_blast(self, event: BlockExplodeEvent):
        return self.allowed("blast", event.block.location, targets=[point(b.location) for b in event.block_list])

    def piston(self, event, *, pulling):
        # Check the destination of the last pushed block too. Slime and honey can pull
        # neighboring blocks off this line, so check the larger area in the claim index.
        targets = []
        # Endstone reports the direction of movement. During retraction the head
        # and pulled block are opposite that direction, in front of the base.
        for distance in ((-1, -2) if pulling else range(1, 14)):
            block = event.block.get_relative(event.direction, distance)
            if block.type in ("minecraft:slime", "minecraft:slime_block", "minecraft:honey_block"):
                return self.allowed("sticky", event.block.location)
            targets.append(point(block.location))
            if not pulling and block.type == "minecraft:air":
                break
            if container(block.type) and distance not in (-1, 13):
                destination = event.block.get_relative(event.direction, distance + 1)
                targets.extend(self.inventory_links(destination, block))
        return self.allowed("cross", event.block.location, targets=targets)

    @guard
    def extend(self, event: BlockPistonExtendEvent):
        return self.piston(event, pulling=False)

    @guard
    def retract(self, event: BlockPistonRetractEvent):
        return self.piston(event, pulling=True)
