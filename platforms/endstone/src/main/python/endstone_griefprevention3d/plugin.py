"""Endstone lifecycle, online player identity and native Bedrock commands."""
from pathlib import Path
import shlex

from endstone import Player
from endstone.event import PlayerJoinEvent, PlayerQuitEvent, event_handler
from endstone.inventory import ItemStack
from endstone.plugin import Plugin

from .engine import Engine, EngineError
from .protection import Protection, item_name, point, world

COMMANDS = {
    "claim": "Claim land, inspect it, resize it or manage trust",
    "claimkit": "Receive the configured claim tools",
    "claimslist": "List your claims and available blocks",
    "trust": "Allow building in this claim",
    "accesstrust": "Allow access in this claim",
    "containertrust": "Allow container use in this claim",
    "managetrust": "Allow a player to manage trust",
    "untrust": "Revoke a player's permissions",
    "trustlist": "List trust in this claim",
    "abandonclaim": "Remove the claim you are standing in",
    "extendclaim": "Move a boundary",
    "mergeclaims": "Merge adjacent claims",
    "restrictsubclaim": "Toggle permission inheritance",
    "claimpvp": "Change PvP in this claim",
    "basicclaims": "Return to basic claims",
    "aclaim": "Manage administrative claims",
    "adminclaims": "Create administrative claims",
    "deleteclaim": "Delete the current claim as staff",
    "ignoreclaims": "Toggle staff interaction access",
}


class GriefPrevention3D(Plugin):
    prefix = "GP3D"
    api_version = "0.11"
    commands = {name: {"description": desc, "usages": [f"/{name} [args: message]"],
                       "permissions": ["griefprevention.commands"]} for name, desc in COMMANDS.items()}
    permissions = {
        "griefprevention.commands": {"description": "Use GP3D commands", "default": True},
        "griefprevention.claimkit": {"description": "Receive a claim kit", "default": True},
        "griefprevention.claimkit.others": {"description": "Give another player a kit", "default": "op"},
        "griefprevention.claimkit.bypass": {"description": "Ignore kit cooldowns", "default": "op"},
    }

    def on_enable(self):
        self.engine = None
        self.sessions = {}
        self.last_active = {}
        self.failed = False
        try:
            self.engine = Engine(Path("plugins/GriefPreventionData"), self.server.online_mode)
            self.protection = Protection(self)
            self.register_events(self)
            self.register_events(self.protection)
            for player in self.server.online_players:
                self._join(player)
            self.server.scheduler.run_task(self, self._tick, delay=1200, period=1200)
            self.server.scheduler.run_task(self, self._check_access, delay=10, period=10)
            self.logger.info("Experimental Bedrock protection enabled")
        except Exception as error:
            self.fail(error)

    def fail(self, error):
        if not self.failed:
            self.failed = True
            self.logger.error(f"GP3D cannot protect this world, stopping server. {error}")
            self.server.shutdown()

    def on_disable(self):
        if self.engine is not None:
            self.engine.close()

    def _join(self, player):
        token = str(player.runtime_id)
        accepted = self.engine.call("join", session=token, name=player.name, xuid=player.xuid,
                                    staff=player.is_op)
        if not accepted["allowed"]:
            player.kick("GP3D could not verify a unique player identity.")
            return
        self.sessions[token] = (player.unique_id, player.name, player.xuid)

    @event_handler
    def join(self, event: PlayerJoinEvent):
        try:
            self._join(event.player)
        except Exception as error:
            self.fail(error)

    @event_handler
    def quit(self, event: PlayerQuitEvent):
        token = str(event.player.runtime_id)
        self.protection.forget(token)
        if self.sessions.pop(token, None) is not None:
            self.last_active.pop(token, None)
            try:
                self.engine.call("quit", session=token)
            except EngineError as error:
                self.fail(error)

    def _check_access(self):
        try:
            self.protection.recheck()
        except EngineError as error:
            self.fail(error)

    def _tick(self):
        try:
            for player in self.server.online_players:
                here = (world(player.dimension), point(player.location))
                token = str(player.runtime_id)
                if self.last_active.get(token) != here:
                    self.last_active[token] = here
                    self.request("accrue", player)
        except EngineError as error:
            self.fail(error)

    def request(self, op, player=None, location=None, **fields):
        if self.failed:
            raise EngineError("GP3D protection unavailable")
        if player is not None:
            token = str(player.runtime_id)
            if self.sessions.get(token) != (player.unique_id, player.name, player.xuid):
                return {"allowed": False, "messages": [], "markers": []}
            fields.update(session=token, staff=player.is_op)
        if location is not None:
            fields.update(world=world(location.dimension), point=point(location))
        return self.engine.call(op, **fields)

    def show(self, player, result):
        for line in result["messages"]:
            player.send_message(line)
        for x, y, z, role in result["markers"]:
            particle = "minecraft:basic_flame_particle" if role == "CORNER" else "minecraft:basic_crit_particle"
            player.spawn_particle(particle, x + 0.5, y + 1.15, z + 0.5)

    def _kit(self, sender, names):
        others = sender.has_permission("griefprevention.claimkit.others")
        if not sender.has_permission("griefprevention.claimkit") or (names and not others):
            sender.send_message("§cYou don't have permission to do that.")
            return
        target = self.server.get_player(names[0]) if names else sender
        free, limits = [], {}
        if target:
            inv = target.inventory
            free = [index for index in range(min(inv.size, 36)) if not inv.get_item(index)]
            for name in self.engine.kit:
                try:
                    stack = ItemStack("minecraft:" + name.lower())
                    if item_name(stack) == "minecraft:" + name.lower():
                        limits[name] = stack.max_stack_size
                except (ValueError, RuntimeError):
                    pass
        result = self.request("kit", sender, args=["kit", *names], limits=limits, slots=len(free),
                              recipient=str(target.runtime_id) if target else None, others=others,
                              bypass=sender.has_permission("griefprevention.claimkit.bypass"))
        for slot, item in zip(free, result["items"]):
            inv.set_item(slot, ItemStack("minecraft:" + item["name"].lower(), item["count"]))
        if "notice" in result:
            target.send_message(result["notice"])
        self.show(sender, result)

    def on_command(self, sender, command, args):
        if not isinstance(sender, Player):
            sender.send_message("Run this command in game.")
            return True
        try:
            words = shlex.split(" ".join(args))
        except ValueError:
            sender.send_message("§cCheck the quotation marks around the player name.")
            return True
        try:
            if command.name == "claimkit" or (command.name == "claim" and words and words[0].lower() == "kit"):
                self._kit(sender, words if command.name == "claimkit" else words[1:])
                return True
            loc = sender.location
            result = self.request("command", sender, loc, label=command.name, args=words, yaw=loc.yaw, pitch=loc.pitch)
            self.show(sender, result)
            self.protection.recheck()
        except EngineError as error:
            self.fail(error)
        return True
