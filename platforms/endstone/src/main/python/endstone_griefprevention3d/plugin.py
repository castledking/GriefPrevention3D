"""Endstone lifecycle, online player identity and native Bedrock commands."""
from pathlib import Path
import shlex

import yaml
from endstone import Player
from endstone.event import PlayerJoinEvent, PlayerQuitEvent, event_handler
from endstone.inventory import ItemStack
from endstone.plugin import Plugin

from .engine import Engine, EngineError
from .protection import Protection, inspect_boundary, item_name, point, world

COMMANDS = {
    "claim": "Claim land, inspect it, resize it or manage trust",
    "create": "Create a claim here",
    "claimkit": "Receive the configured claim tools",
    "scrollresize": "Aim and scroll to resize a shaped subdivision",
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
    "basicclaims3d": "Select opposite corners of your own height-limited claim",
    "subdivideclaims": "Select two corners of a subdivision with the golden shovel",
    "subdivide3d": "Select opposite corners of a 3D subdivision",
    "shapedclaims": "Outline a shaped claim with the golden shovel",
    "shapedsubdivideclaims": "Outline a shaped subdivision with the golden shovel",
    "shapedsubdivide3d": "Outline a shaped subdivision and select its other height",
    "aclaim": "Manage administrative claims",
    "adminclaims": "Create administrative claims",
    "adminclaims3d": "Select opposite corners of a 3D administrative claim",
    "adminclaimslist": "List administrative claims",
    "adjustbonusclaimblocks": "Add or subtract bonus claim blocks for an online player",
    "setaccruedclaimblocks": "Set an online player's accrued claim blocks",
    "makeadmin": "Convert a player claim to an administrative claim",
    "makebasic": "Convert an administrative claim to a player claim",
    "transferclaim": "Transfer this claim to another player",
    "deleteclaim": "Delete the current claim as staff",
    "ignoreclaims": "Toggle staff interaction access",
}

ALIASES = {
    "basicclaims": ["bc"],
    "scrollresize": ["sr", "src", "scrollresizeclaim"],
    "subdivideclaims": ["sc", "subdivideclaim"],
    # Endstone's usage parser requires an alphabetic command name. Aliases may start with a digit.
    "basicclaims3d": ["3dbasicclaims", "3dclaims", "3dc"],
    "subdivide3d": ["3dsubdivideclaims", "3dsubdivideclaim", "3dsc", "sc3d", "3dsubdivide"],
    "shapedclaims": ["shapedclaim"],
    "shapedsubdivideclaims": ["shapedsubdivideclaim", "ssc", "shapedsubdivide"],
    "shapedsubdivide3d": ["3dshapedsubdivideclaims", "3dshapedsubdivideclaim", "3dssc"],
    "adminclaims": ["ac", "aclaims"],
    "adminclaims3d": ["3dadminclaims", "adminclaim3d", "3dadminclaim", "3dac"],
    "adjustbonusclaimblocks": ["acb"],
    "setaccruedclaimblocks": ["scb"],
    "transferclaim": ["giveclaim"],
    "ignoreclaims": ["ic"],
    "trust": ["tr"],
    "untrust": ["ut"],
    "accesstrust": ["at"],
    "containertrust": ["ct"],
    "managetrust": ["mt"],
    "claimslist": ["claimlist", "listclaims"],
    "abandonclaim": ["unclaim", "declaim", "removeclaim", "disclaim"],
    "restrictsubclaim": ["rsc"],
    "extendclaim": ["expandclaim", "resizeclaim"],
    "mergeclaims": ["mergeclaim"],
}


def configure_fire_tick(server, logger, config):
    # Endstone 0.11.18 has no cancellable fire tick. Never change a persistent
    # level gamerule without an explicit setting in the server's own config.
    settings = yaml.safe_load(config.read_text(encoding="utf-8"))
    for section in ("GriefPrevention", "Endstone"):
        if settings is None:
            break
        if not isinstance(settings, dict):
            raise ValueError("Expected a mapping in GP3D config.yml")
        settings = settings.get(section)
    if settings is None:
        settings = {}
    if not isinstance(settings, dict) or not isinstance(settings.get("DisableFireTick", False), bool):
        raise ValueError("GriefPrevention.Endstone.DisableFireTick must be true or false")
    if not settings.get("DisableFireTick", False):
        logger.warning("Endstone cannot stop natural fire at claim boundaries. Leaving doFireTick unchanged. "
                       "Set GriefPrevention.Endstone.DisableFireTick to true to stop fire spread server-wide.")
        return
    if not server.dispatch_command(server.command_sender, "gamerule dofiretick false"):
        raise EngineError("Could not disable doFireTick as requested in config.yml")
    logger.info("Disabled doFireTick server-wide. This level setting persists until changed.")


class GriefPrevention3D(Plugin):
    prefix = "GP3D"
    api_version = "0.11"
    commands = {name: {"description": desc, "aliases": ALIASES.get(name, []),
                       "usages": [f"/{name} [args: message]"],
                       "permissions": ["griefprevention.commands"]} for name, desc in COMMANDS.items()}
    permissions = {
        "griefprevention.commands": {"description": "Use GP3D commands", "default": True},
        "griefprevention.claims": {"description": "Use player claim tools", "default": True,
                                  "children": {"griefprevention.3dclaims": True}},
        "griefprevention.3dclaims": {"description": "Create and resize height-limited player claims",
                                    "default": True},
        "griefprevention.claimkit": {"description": "Receive a claim kit", "default": True},
        "griefprevention.claimkit.others": {"description": "Give another player a kit", "default": "op"},
        "griefprevention.claimkit.bypass": {"description": "Ignore kit cooldowns", "default": "op"},
    }

    def on_enable(self):
        self.engine = None
        self.sessions = {}
        self.scrolling = set()
        self.last_active = {}
        self.failed = False
        try:
            data = Path("plugins/GriefPreventionData")
            self.engine = Engine(data, self.server.online_mode, self._inspect)
            configure_fire_tick(self.server, self.logger, data / "config.yml")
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

    def _inspect(self, key, columns, floor, ceiling):
        for dimension in self.server.level.dimensions:
            if world(dimension) == key:
                return inspect_boundary(dimension, columns, floor, ceiling)
        return "unloaded"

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
        self.scrolling.discard(token)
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
            if op in ("command", "shovel", "scroll"):
                fields["canClaim3D"] = (player.has_permission("griefprevention.claims")
                                        and player.has_permission("griefprevention.3dclaims"))
        if location is not None:
            fields.update(world=world(location.dimension), point=point(location))
        reply = self.engine.call(op, **fields)
        if player is not None and op in ("command", "scroll", "shovel", "reset"):
            if reply.get("scrolling"):
                self.scrolling.add(token)
            else:
                self.scrolling.discard(token)
        return reply

    def scroll(self, player, action, event=None):
        loc = player.location
        look = loc.direction
        inventory = player.inventory
        slot = event.previous_slot if event else inventory.held_item_slot
        item = inventory.get_item(slot)
        reply = self.request("scroll", player, loc, label=action, previousSlot=slot,
                             newSlot=event.new_slot if event else slot,
                             shovel=bool(item and item_name(item) == "minecraft:golden_shovel"),
                             ray=[loc.x, loc.y + (1.27 if player.is_sneaking else 1.62), loc.z,
                                  look.x, look.y, look.z])
        self.show(player, reply)
        if action == "apply":
            self.protection.recheck()
        return reply["allowed"]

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
            if command.name == "scrollresize" or (command.name == "claim" and words and words[0].lower() in ("scrollresize", "sr")):
                options = words if command.name == "scrollresize" else words[1:]
                if options and (len(options) != 1 or options[0].lower() not in ("apply", "cancel")):
                    sender.send_message("§e/sr [apply|cancel]")
                    return True
                self.scroll(sender, options[0].lower() if options else "start")
                return True
            loc = sender.location
            result = self.request("command", sender, loc, label=command.name, args=words, yaw=loc.yaw, pitch=loc.pitch)
            self.show(sender, result)
            self.protection.recheck()
        except EngineError as error:
            self.fail(error)
        return True
