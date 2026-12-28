// Loopback fixture for Endstone 0.11.18, Bedrock protocol 2259. The server and clients
// run together in a private network namespace. No Microsoft accounts or external peers.
package main

import (
	"bufio"
	"fmt"
	"log"
	"log/slog"
	"os"
	"strings"
	"time"

	"github.com/df-mc/go-nethernet"
	"github.com/go-gl/mathgl/mgl32"
	"github.com/google/uuid"
	"github.com/pion/webrtc/v5"
	"github.com/sandertv/gophertunnel/minecraft"
	"github.com/sandertv/gophertunnel/minecraft/protocol"
	"github.com/sandertv/gophertunnel/minecraft/protocol/login"
	"github.com/sandertv/gophertunnel/minecraft/protocol/packet"
)

func must(err error) {
	if err != nil {
		log.Fatal(err)
	}
}

func main() {
	if len(os.Args) != 2 || (os.Args[1] != "TestGuest" && os.Args[1] != "TestStaff" && os.Args[1] != "TestOwner") {
		log.Fatal("expected one fixture name")
	}
	name := os.Args[1]
	minecraft.RegisterNetwork("local", func(l *slog.Logger) minecraft.Network {
		settings := nethernet.NewSettingEngine()
		// NetherNet needs one local non-loopback candidate for ICE.
		settings.SetIPFilter(func(info webrtc.IPFilterInfo) bool { return info.IP.String() == "192.0.2.1" })
		return minecraft.NetherNet{Log: l, Dialer: nethernet.Dialer{API: webrtc.NewAPI(webrtc.WithSettingEngine(settings))}}
	})
	id := uuid.NewSHA1(uuid.NameSpaceDNS, []byte(name+".gp3d.test")).String()
	d := minecraft.Dialer{ClientData: login.ClientData{DeviceID: login.DeviceID(id), SelfSignedID: id, PlatformOfflineID: id, ClientRandomID: int64(uuid.MustParse(id).ID())}, IdentityData: login.IdentityData{DisplayName: name, Identity: id}}
	c, e := d.DialTimeout("local", "http://127.0.0.1:19132", 20*time.Second)
	must(e)
	defer c.Close()
	must(c.DoSpawnTimeout(30 * time.Second))
	gd := c.GameData()
	fmt.Printf("SPAWN %s %d %v\n", name, gd.EntityRuntimeID, gd.PlayerPosition)

	incoming := make(chan packet.Packet)
	lines := make(chan string)
	go func() {
		defer close(incoming)
		for {
			pk, e := c.ReadPacket()
			if e != nil {
				fmt.Println("DISCONNECTED")
				return
			}
			incoming <- pk
		}
	}()
	go func() {
		defer close(lines)
		s := bufio.NewScanner(os.Stdin)
		for s.Scan() {
			lines <- s.Text()
		}
	}()
	var held protocol.ItemInstance
	var hotbar [9]protocol.ItemInstance
	var chest []protocol.ItemInstance
	var request int32 = 1
	var win *packet.ContainerOpen
	blocks := map[protocol.BlockPos]uint32{}
	pos := gd.PlayerPosition
	tick := time.NewTicker(time.Second / 20)
	defer tick.Stop()
	input := packet.PlayerAuthInput{
		InputData: protocol.NewInputFlags(packet.InputFlagCount), InputMode: packet.InputModeMouse,
		InteractionModel: packet.InteractionModelCrosshair, CameraOrientation: mgl32.Vec3{0, -0.7, 0.7},
		Pitch: 45, InteractPitch: 45,
	}
	must(c.WritePacket(&packet.ServerBoundLoadingScreen{Type: packet.LoadingScreenTypeEnd}))
	for {
		select {
		case pk, ok := <-incoming:
			if !ok {
				return
			}
			switch m := pk.(type) {
			case *packet.AvailableCommands:
				var aliases []string
				for _, cmd := range m.Commands {
					if cmd.AliasesOffset >= uint32(len(m.Enums)) {
						continue
					}
					for _, index := range m.Enums[cmd.AliasesOffset].ValueIndices {
						if index >= uint32(len(m.EnumValues)) {
							continue
						}
						if alias := m.EnumValues[index]; alias != cmd.Name {
							aliases = append(aliases, alias)
						}
					}
				}
				fmt.Println("ALIASES", strings.Join(aliases, " "))
			case *packet.CommandOutput:
				for _, o := range m.OutputMessages {
					fmt.Printf("CMD %s %v\n", o.Message, o.Parameters)
				}
			case *packet.UpdateAttributes:
				if m.EntityRuntimeID == gd.EntityRuntimeID {
					for _, a := range m.Attributes {
						if a.Name == "minecraft:health" {
							fmt.Println("HEALTH", a.Value)
						}
					}
				}
			case *packet.ActorEvent:
				if m.EntityRuntimeID == gd.EntityRuntimeID && m.EventType == packet.ActorEventHurt {
					fmt.Println("HURT")
				}
			case *packet.SpawnParticleEffect:
				if m.ParticleName == "minecraft:basic_flame_particle" || m.ParticleName == "minecraft:basic_crit_particle" {
					fmt.Println("MARK", m.ParticleName, m.Position)
				}
			case *packet.Text:
				fmt.Println("TEXT", m.Message, m.Parameters)
			case *packet.AddActor:
				if strings.HasSuffix(m.EntityType, "_minecart") {
					fmt.Println("CART", m.EntityType, m.EntityRuntimeID, m.EntityUniqueID, m.Position)
				}
			case *packet.ContainerOpen:
				win = m
				chest = nil
				fmt.Printf("OPEN %d %d %v %d\n", m.WindowID, m.ContainerType, m.ContainerPosition, m.ContainerEntityUniqueID)
			case *packet.ContainerClose:
				win = nil
				fmt.Println("CLOSE", m.WindowID)
			case *packet.MovePlayer:
				if m.EntityRuntimeID == gd.EntityRuntimeID {
					pos = m.Position
					fmt.Println("MOVE", m.Position, m.Mode)
					input.InputData.Set(packet.InputFlagHandledTeleport)
				}
			case *packet.CorrectPlayerMovePrediction:
				fmt.Println("CORRECT", m.Position)
				pos = m.Position
			case *packet.UpdateBlock:
				if m.Layer == 0 {
					blocks[m.Position] = m.NewBlockRuntimeID
					if m.Position[1] >= 199 {
						fmt.Println("BLOCK", m.Position, m.NewBlockRuntimeID)
					}
				}
			case *packet.InventorySlot:
				if m.WindowID == 0 && m.Slot < uint32(len(hotbar)) {
					hotbar[m.Slot] = m.NewItem
				}
				if m.WindowID == 0 && m.Slot == 0 {
					held = m.NewItem
					fmt.Println("SLOT", held.Stack.NetworkID, held.Stack.Count)
				}
			case *packet.ItemStackResponse:
				for _, response := range m.Responses {
					fmt.Println("RESULT", response.Status, response.RequestID)
				}
			case *packet.InventoryContent:
				if win != nil && m.WindowID == uint32(win.WindowID) && len(m.Content) >= 2 {
					chest = m.Content
					fmt.Println("CHEST", chest[0].Stack.Count, chest[1].Stack.Count, chest[1].Stack.NetworkID)
				}

				if m.WindowID == 0 && len(m.Content) > 0 {
					copy(hotbar[:], m.Content)
					held = m.Content[0]
					fmt.Println("SLOT", held.Stack.NetworkID, held.Stack.Count)
				}
			case *packet.Disconnect:
				fmt.Printf("KICK %+v\n", m)
			}
		case <-tick.C:
			// Wait for the first normal position after the BDS spawn placeholder.
			if pos.Y() > 500 {
				continue
			}
			input.Position = pos
			input.Tick++
			input.InputData.Set(packet.InputFlagVerticalCollision)
			must(c.WritePacket(&input))
			input.InputData = protocol.NewInputFlags(packet.InputFlagCount)
			input.ItemInteractionData = protocol.Optional[protocol.UseItemTransactionData]{}
			input.BlockActions = protocol.Optional[[]protocol.PlayerBlockAction]{}
		case line, ok := <-lines:
			if !ok || line == "quit" {
				return
			}
			if strings.HasPrefix(line, "/") {
				must(c.WritePacket(&packet.CommandRequest{CommandLine: line, CommandOrigin: protocol.CommandOrigin{UUID: uuid.New(), Origin: protocol.CommandOriginPlayer}, Version: "latest"}))
			} else if line == "west" {
				input.Yaw, input.HeadYaw, input.InteractYaw = 90, 90, 90
				input.Pitch, input.InteractPitch = 0, 0
				input.CameraOrientation = mgl32.Vec3{-1, 0, 0}
				fmt.Println("LOOK west")
			} else if line == "scroll-up" || line == "scroll-down" {
				// The server should cancel this slot change during /sr and keep the shovel in slot 0.
				slot := byte(8)
				if line == "scroll-down" {
					slot = 1
				}
				must(c.WritePacket(&packet.MobEquipment{EntityRuntimeID: gd.EntityRuntimeID,
					NewItem: hotbar[slot], InventorySlot: slot, HotBarSlot: slot}))
				fmt.Println("SCROLL 0 ->", slot)
			} else if strings.HasPrefix(line, "take ") {
				var slot int
				_, err := fmt.Sscanf(line, "take %d", &slot)
				must(err)
				if win == nil || slot < 0 || slot >= len(chest) {
					fmt.Println("NO_WINDOW")
					continue
				}
				a := &protocol.TakeStackRequestAction{}
				a.Count = byte(chest[slot].Stack.Count)
				a.Source = protocol.StackRequestSlotInfo{Container: protocol.FullContainerName{ContainerID: protocol.ContainerLevelEntity}, Slot: byte(slot), StackNetworkID: chest[slot].StackNetworkID}
				a.Destination = protocol.StackRequestSlotInfo{Container: protocol.FullContainerName{ContainerID: protocol.ContainerCombinedHotBarAndInventory}, Slot: byte(slot + 4)}
				request -= 2
				r := protocol.ItemStackRequest{RequestID: request, Actions: []protocol.StackRequestAction{a}, FilterCause: -1}
				must(c.WritePacket(&packet.ItemStackRequest{Requests: []protocol.ItemStackRequest{r}}))
			} else if strings.HasPrefix(line, "interact ") {
				var target uint64
				_, err := fmt.Sscanf(line, "interact %d", &target)
				must(err)
				use := protocol.UseItemOnEntityTransactionData{TargetEntityRuntimeID: target, ActionType: protocol.UseItemOnEntityActionInteract, HeldItem: held, Position: pos}
				must(c.WritePacket(&packet.InventoryTransaction{TransactionData: &use}))
				fmt.Println("INTERACT", target)
			} else if strings.HasPrefix(line, "attack ") {
				var target uint64
				_, err := fmt.Sscanf(line, "attack %d", &target)
				must(err)
				attack := protocol.UseItemOnEntityTransactionData{TargetEntityRuntimeID: target, ActionType: protocol.UseItemOnEntityActionAttack, HeldItem: held, Position: pos}
				must(c.WritePacket(&packet.InventoryTransaction{TransactionData: &attack}))
				fmt.Println("ATTACK", target)
			} else if line == "close" {
				if win != nil {
					must(c.WritePacket(&packet.ContainerClose{WindowID: win.WindowID, ContainerType: win.ContainerType}))
				}
			} else {
				var act string
				var bp protocol.BlockPos
				_, err := fmt.Sscanf(line, "%s %d %d %d", &act, &bp[0], &bp[1], &bp[2])
				must(err)
				rid := blocks[bp]
				fmt.Println("ACT", act, pos, bp, rid, held.Stack.NetworkID)
				tx := protocol.UseItemTransactionData{
					TriggerType: protocol.TriggerTypePlayerInput, BlockPosition: bp, BlockFace: 1, HeldItem: held, Position: pos,
					ClickedPosition: mgl32.Vec3{0.5, 1, 0.5}, BlockRuntimeID: rid, ClientPrediction: protocol.ClientPredictionSuccess,
				}
				switch act {
				case "click":
					input.InputData.Set(packet.InputFlagPerformItemInteraction)
					input.ItemInteractionData = protocol.Option(tx)
				case "dig":
					input.InputData.Set(packet.InputFlagPerformBlockActions)
					// Use a torch so the survival player can break it in one tick with an empty hand.
					input.BlockActions = protocol.Option([]protocol.PlayerBlockAction{
						{Action: protocol.PlayerActionStartBreak, BlockPos: bp, Face: 1},
						{Action: protocol.PlayerActionPredictDestroyBlock, BlockPos: bp, Face: 1},
					})
				default:
					log.Fatalf("Unknown action %s", act)
				}
			}
		}
	}
}
