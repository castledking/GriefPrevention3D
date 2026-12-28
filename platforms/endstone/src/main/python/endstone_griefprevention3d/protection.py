"""Translate native, cancellable events into GP3D decisions."""
from dataclasses import dataclass
from functools import wraps
from time import monotonic

from endstone import Player
from endstone.event import (
    ActorDamageEvent, ActorExplodeEvent, BlockBreakEvent, BlockExplodeEvent, BlockFormEvent, BlockFromToEvent,
    BlockPistonExtendEvent, BlockPistonRetractEvent, BlockPlaceEvent, EventPriority,
    PacketReceiveEvent, PacketSendEvent, PlayerDeathEvent, PlayerDimensionChangeEvent, PlayerDropItemEvent,
    PlayerInteractActorEvent, PlayerInteractEvent, PlayerItemHeldEvent, event_handler,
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
CARTS = {"minecraft:chest_minecart", "minecraft:hopper_minecart"}
RAILS = {"minecraft:rail", "minecraft:golden_rail", "minecraft:detector_rail", "minecraft:activator_rail"}
IGNITERS = {"minecraft:flint_and_steel", "minecraft:fire_charge", "minecraft:lava_bucket"}
CONTAINERS = CHESTS | {
    "minecraft:barrel", "minecraft:furnace", "minecraft:lit_furnace", "minecraft:blast_furnace",
    "minecraft:lit_blast_furnace", "minecraft:smoker", "minecraft:lit_smoker", "minecraft:brewing_stand",
    "minecraft:hopper", "minecraft:dispenser", "minecraft:dropper", "minecraft:crafter",
    "minecraft:shulker_box", "minecraft:undyed_shulker_box",
}
AUTOMATION = {"minecraft:hopper", "minecraft:dropper"}
DISPENSER = "minecraft:dispenser"
# Bedrock's facing_direction order for container outputs. Hopper intake is always above.
FACES = ((0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1), (-1, 0, 0), (1, 0, 0))


def container(kind):
    return kind in CONTAINERS or kind.endswith("_shulker_box")


def transfers(block, offset):
    if block.type not in AUTOMATION:
        return False
    if block.type == "minecraft:hopper" and offset == (0, 1, 0):
        return True
    return faces(block, offset)


def faces(block, offset):
    facing = block.data.block_states.get("facing_direction")
    # If the host omits orientation, check all adjacent inventories conservatively.
    return type(facing) is not int or facing not in range(6) or FACES[facing] == offset


def connected(block, other, offset):
    # A hopper cart can extract from above the track without a transfer
    # event. Hoppers can also drain a cart sitting on a rail above them.
    if block.type in RAILS or other.type in RAILS:
        if not offset[1]:
            return False
        lower, upper = (block.type, other.type) if offset[1] > 0 else (other.type, block.type)
        return (lower in RAILS and container(upper)) or (lower == "minecraft:hopper" and upper in RAILS)
    if not container(block.type) or not container(other.type):
        return False
    return transfers(block, offset) or transfers(other, tuple(-n for n in offset))


def automated_chest(block, x, z, chunks):
    for dx, dy, dz in FACES:
        if ((x + dx) >> 4, (z + dz) >> 4) not in chunks:
            return None
        if connected(block, block.get_relative(dx, dy, dz), (dx, dy, dz)):
            return True
    return False


def inspect_boundary(dimension, columns, floor, ceiling):
    """Read the proposed surface only. Never load terrain to validate a claim edit."""
    footprint = {tuple(column) for column in columns}
    chunks = {(chunk.x, chunk.z) for chunk in dimension.loaded_chunks}
    if any((x >> 4, z >> 4) not in chunks for x, z in footprint):
        return "unloaded"
    # A full-height claim has no vertical neighbors. On a 2D edit only
    # the perimeter columns can split existing inventory connections.
    ends = set()
    if floor > -64:
        ends.add(floor)
    if ceiling < 319:
        ends.add(ceiling)
    surface = []
    cells = 0
    tops = {}

    def top(x, z):
        if (x, z) not in tops:
            tops[x, z] = dimension.get_highest_block_y_at(x, z)
        return tops[x, z]

    for x, z in footprint:
        horizontal = tuple((dx, 0, dz) for dx, _, dz in FACES[2:] if (x + dx, z + dz) not in footprint)
        if any(((x + dx) >> 4, (z + dz) >> 4) not in chunks for dx, _, dz in horizontal):
            return "unloaded"
        if horizontal:
            last = ceiling
            if not ends:
                # Full-height walls need no checks above the last non-air block
                # on BOTH sides. An outside dispenser can face an empty column.
                last = min(ceiling, max(top(x, z), *(top(x + dx, z + dz) for dx, _, dz in horizontal)))
            heights = range(floor, last + 1)
        elif ends:
            heights = ends
        else:
            continue
        cells += len(heights)
        if cells > 16384:
            return "large"
        surface.append((x, z, horizontal, heights))

    for x, z, horizontal, heights in surface:
        for y in heights:
            block = dimension.get_block_at(x, y, z)
            offsets = horizontal
            if y == floor and y > -64:
                offsets += (FACES[0],)
            if y == ceiling and y < 319:
                offsets += (FACES[1],)
            kind = block.type
            for offset in offsets:
                dx, dy, dz = offset
                # Endstone has no dispense event. An outlet can light air on the
                # opposite side of the new wall, even with no inventory there.
                if kind == DISPENSER and faces(block, offset):
                    return "dispenser"
                other = block.get_relative(*offset)
                if other.type == DISPENSER and faces(other, (-dx, -dy, -dz)):
                    return "dispenser"
                if connected(block, other, offset):
                    return "rail" if kind in RAILS or other.type in RAILS else "linked"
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


@dataclass
class ContainerView:
    dimension: str
    pos: tuple[int, int, int]
    neighbors: tuple = ()
    cart_id: int | None = None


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
                self.viewers[token] = (window, origin)
        elif token in self.viewers and self.viewers[token][0] == window:
            self.forget(token)

    def _can_view(self, player, view, movement=False):
        if view.cart_id is not None:
            # Never keep a native entity reference across ticks. A cart may be
            # removed, unloaded or moved while its inventory is still open.
            dimension = player.dimension
            if world(dimension) != view.dimension:
                return False
            cart = next((a for a in dimension.actors if a.id == view.cart_id), None)
            if cart is None or not cart.is_valid or cart.type not in CARTS:
                return False
            current = point(cart.location)
            if movement and current == view.pos:
                return True
            view.pos = current
        if not self.plugin.request("use", player, world=view.dimension, point=view.pos)["allowed"]:
            return False
        return not view.neighbors or self.plugin.request(
            "cross", world=view.dimension, point=view.pos, targets=view.neighbors)["allowed"]

    def _check_viewer(self, player, token, view, movement=False):
        if self._can_view(player, view, movement):
            return True
        # Endstone 0.11 has no server-side inventory close. A client-only close
        # leaves the server accepting item transfers against the previous menu.
        self.forget(token)
        player.kick("Container access changed. Reconnect to continue playing.")
        return False

    def recheck(self):
        if self.viewers:
            for player in self.plugin.server.online_players:
                token = str(player.runtime_id)
                if token in self.viewers:
                    self._check_viewer(player, token, self.viewers[token][1])

    @guard
    def cart_transfer(self, event: PacketReceiveEvent):
        # Bedrock 26.71 InventoryTransaction, PlayerAuthInput (can carry a
        # stack request) and ItemStackRequest. Check before the server acts.
        if not self.viewers or event.packet_id not in (30, 144, 147) or not event.player:
            return True
        token = str(event.player.runtime_id)
        if token not in self.viewers:
            return True
        view = self.viewers[token][1]
        return view.cart_id is None or self._check_viewer(event.player, token, view, movement=event.packet_id == 144)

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
        if not container(state.type) and state.type not in RAILS:
            return []
        targets = cls.adjacent_chests(destination, state.type)
        for dx, dy, dz in FACES:
            other = destination.get_relative(dx, dy, dz)
            # Check the block in front of a newly placed or piston-moved
            # dispenser, including air that could receive fire or a bucket.
            if state.type == DISPENSER and faces(state, (dx, dy, dz)):
                targets.append(point(other.location))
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
                self.pending[token] = ContainerView(world(block.dimension), point(block.location), tuple(neighbors))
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
        actor, player = event.actor, event.player
        token = str(player.runtime_id)
        self.pending.pop(token, None)
        if actor.type not in CARTS:
            return self.allowed("build", actor.location, player)
        if not self.allowed("use", actor.location, player):
            return False
        self.pending[token] = ContainerView(world(actor.dimension), point(actor.location), cart_id=actor.id)
        return True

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
            if (container(block.type) or block.type in RAILS) and distance not in (-1, 13):
                destination = event.block.get_relative(event.direction, distance + 1)
                targets.extend(self.inventory_links(destination, block))
        return self.allowed("cross", event.block.location, targets=targets)

    @guard
    def extend(self, event: BlockPistonExtendEvent):
        return self.piston(event, pulling=False)

    @guard
    def retract(self, event: BlockPistonRetractEvent):
        return self.piston(event, pulling=True)
