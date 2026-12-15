package org.rsmod.content.other.commands

import com.github.michaelbull.logging.InlineLogger
import jakarta.inject.Inject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import org.rsmod.annotations.InternalApi
import org.rsmod.api.config.refs.modlevels
import org.rsmod.api.db.DatabaseConnection
import org.rsmod.api.db.gateway.GameDbManager
import org.rsmod.api.db.gateway.model.GameDbResult
import org.rsmod.api.db.gateway.model.isErr
import org.rsmod.api.invtx.invAdd
import org.rsmod.api.invtx.invClear
import org.rsmod.api.player.forceDisconnect
import org.rsmod.api.player.hit.modifier.NoopPlayerHitModifier
import org.rsmod.api.player.hit.queueHit
import org.rsmod.api.player.isValidTarget
import org.rsmod.api.player.output.ChatType
import org.rsmod.api.player.output.MiscOutput
import org.rsmod.api.player.output.mes
import org.rsmod.api.player.protect.ProtectedAccessLauncher
import org.rsmod.api.player.protect.ProtectedAccess
import org.rsmod.api.player.stat.PlayerSkillXP
import org.rsmod.api.player.stat.hitpoints
import org.rsmod.api.player.stat.stat
import org.rsmod.api.player.stat.statAdvance
import org.rsmod.api.player.stat.statSub
import org.rsmod.api.player.ui.PlayerInterfaceUpdates
import org.rsmod.api.player.vars.VarPlayerIntMapSetter
import org.rsmod.api.player.vars.resyncVar
import org.rsmod.api.realm.Realm
import org.rsmod.api.repo.loc.LocRepository
import org.rsmod.api.repo.npc.NpcRepository
import org.rsmod.api.type.symbols.name.NameMapping
import org.rsmod.api.utils.format.formatAmount
import org.rsmod.api.utils.system.SafeServiceExit
import org.rsmod.game.GameUpdate
import org.rsmod.game.MapClock
import org.rsmod.game.cheat.Cheat
import org.rsmod.game.entity.Npc
import org.rsmod.game.entity.Player
import org.rsmod.game.entity.PlayerList
import org.rsmod.game.entity.player.PlayerUid
import org.rsmod.game.entity.npc.NpcMode
import org.rsmod.game.hit.HitType
import org.rsmod.game.loc.LocAngle
import org.rsmod.game.loc.LocEntity
import org.rsmod.game.loc.LocInfo
import org.rsmod.game.loc.LocShape
import org.rsmod.game.stat.PlayerSkillXPTable
import org.rsmod.game.type.loc.LocTypeList
import org.rsmod.game.type.mod.ModLevelTypeList
import org.rsmod.game.type.mod.UnpackedModLevelType
import org.rsmod.game.type.npc.UnpackedNpcType
import org.rsmod.game.type.npc.NpcTypeList
import org.rsmod.game.type.obj.ObjTypeList
import org.rsmod.game.type.seq.SeqTypeList
import org.rsmod.game.type.spot.SpotanimTypeList
import org.rsmod.game.type.stat.StatType
import org.rsmod.game.type.stat.StatTypeList
import org.rsmod.game.type.varbit.VarBitTypeList
import org.rsmod.game.type.varp.VarpTypeList
import org.rsmod.map.CoordGrid
import org.rsmod.map.square.MapSquareGrid
import org.rsmod.map.square.MapSquareKey
import org.rsmod.map.zone.ZoneGrid
import org.rsmod.map.zone.ZoneKey
import org.rsmod.objtx.TransactionResult
import org.rsmod.plugin.scripts.PluginScript
import org.rsmod.plugin.scripts.ScriptContext
import org.rsmod.routefinder.loc.LocLayerConstants
import org.simmetrics.metrics.StringMetrics

class AdminCommands
@Inject
constructor(
    private val protectedAccess: ProtectedAccessLauncher,
    private val playerList: PlayerList,
    private val statTypes: StatTypeList,
    private val seqTypes: SeqTypeList,
    private val spotTypes: SpotanimTypeList,
    private val locTypes: LocTypeList,
    private val npcTypes: NpcTypeList,
    private val objTypes: ObjTypeList,
    private val modLevelTypes: ModLevelTypeList,
    private val varpTypes: VarpTypeList,
    private val varBitTypes: VarBitTypeList,
    private val realm: Realm,
    private val db: GameDbManager,
    private val mapClock: MapClock,
    private val locRepo: LocRepository,
    private val npcRepo: NpcRepository,
    private val names: NameMapping,
    private val update: GameUpdate,
) : PluginScript() {
    private val logger = InlineLogger()

    private var scheduledShutdown: ScheduledFuture<*>? = null

    private val levenshteinMetric = StringMetrics.levenshtein()

    override fun ScriptContext.startup() {
        onCommand("master", "Max out all stats", ::master)
        onCommand("reset", "Reset all stats", ::reset)
        onOwnerCommand("setrank", "Set an account rank to admin or owner", ::setRank) {
            invalidArgs = "Use as ::setrank account_name admin|owner"
        }
        onOwnerCommand("who", "List online players", ::who)
        onOwnerCommand("announce", "Send a server-wide announcement", ::announce) {
            invalidArgs = "Use as ::announce message"
        }
        onOwnerCommand("teleto", "Teleport to an online player", ::teleTo) {
            invalidArgs = "Use as ::teleto player_name"
        }
        onOwnerCommand("kick", "Disconnect an online player", ::kick) {
            invalidArgs = "Use as ::kick player_name"
        }
        onOwnerCommand("kill", "Kill an online player through normal damage handling", ::kill) {
            invalidArgs = "Use as ::kill player_name"
        }
        onOwnerCommand("shutdown", "Shut down the server after 1 to 10 minutes", ::shutdown) {
            invalidArgs = "Use as ::shutdown 1-10"
        }
        onOwnerCommand("shudown", "Alias for ::shutdown", ::shutdown) {
            invalidArgs = "Use as ::shudown 1-10"
        }
        onOwnerCommand(
            "shutdown5secondes",
            "Shut down the server after five seconds",
            ::shutdownFiveSeconds,
        )
        onOwnerCommand("cancelshutdown", "Cancel a scheduled server shutdown", ::cancelShutdown)
        onOwnerCommand("item", "Spawn items by ID or name", ::item) {
            invalidArgs = "Use as ::item item_id_or_name amount (1-${Int.MAX_VALUE})"
        }
        onOwnerCommand("npc", "Spawn a respawning NPC by ID or name", ::spawnNpc) {
            invalidArgs = "Use as ::npc npc_id_or_name"
        }
        onOwnerCommand("tempnpc", "Spawn an NPC that will not respawn when killed", ::spawnTempNpc) {
            invalidArgs = "Use as ::tempnpc npc_id_or_name"
        }
        onOwnerCommand("npclist", "Search NPCs by ID or name", ::npcList) {
            invalidArgs = "Use as ::npclist [npc_name_or_id]"
        }
        onOwnerCommand("tempnpclist", "Search and temporarily spawn NPCs", ::tempNpcList) {
            invalidArgs = "Use as ::tempnpclist [npc_name_or_id]"
        }
        onCommand("mypos", "Get current coordinates", ::mypos)
        onCommand("tele", "Teleport to coordgrid", ::tele) {
            invalidArgs = "Use as ::tele level mx mz lx lz (ex: 0 50 50 0 0)"
        }
        onCommand("telezone", "Teleport to zone key", ::teleZone) {
            invalidArgs = "Use as ::telezone zoneX zoneY level (ex: 400 400 0)"
        }
        onCommand("anim", "Play animation", ::anim)
        onCommand("spot", "Play spotanim", ::spotanim) {
            invalidArgs = "Use as ::spot spotanimDebugNameOrId (ex: fx_emote_party01_active)"
        }
        onCommand("locadd", "Spawn loc", ::locAdd) {
            invalidArgs = "Use as ::locadd duration locDebugNameOrId (ex: 100 bookcase)"
        }
        onCommand("locdel", "Remove loc", ::locDel) { invalidArgs = "Use as ::locdel duration" }
        onCommand("npcadd", "Spawn npc", ::npcAdd) {
            invalidArgs = "Use as ::npcadd duration npcDebugNameOrId (ex: 100 prison_pete)"
        }
        onCommand("invadd", "Spawn obj into inv", ::invAdd)
        onCommand("invclear", "Remove all objs from inv", ::invClear)
        onCommand("varp", "Set varp value", ::setVarp) {
            invalidArgs = "Use as ::varp debugNameOrId value (ex: option_run 1)"
        }
        onCommand("varbit", "Set varbit value", ::setVarBit) {
            invalidArgs = "Use as ::varbit debugNameOrId value (ex: emote_hotline_bling 1)"
        }
        onCommand("reboot", "Reboots the game world, applying packed changes", ::reboot)
        onCommand("slowreboot", "Reboots the game world, with a timer", ::slowReboot)
    }

    private fun master(cheat: Cheat) = with(cheat) { player.setStatLevels(level = 99) }

    private fun reset(cheat: Cheat) = with(cheat) { player.setStatLevels(level = 1) }

    private fun who(cheat: Cheat) =
        with(cheat) {
            val online = playerList.toList().sortedBy { it.username.lowercase() }
            player.mes("Players online: ${online.size}")
            online.take(MAX_WHO_RESULTS).forEach {
                player.mes(it.displayName.ifBlank { it.username })
            }
            val remaining = online.size - MAX_WHO_RESULTS
            if (remaining > 0) {
                player.mes("...and $remaining more.")
            }
        }

    private fun announce(cheat: Cheat) =
        with(cheat) {
            val message = args.joinToString(" ").take(MAX_ANNOUNCEMENT_LENGTH)
            if (message.isBlank()) {
                player.mes("Announcement cannot be empty.")
                return
            }
            for (online in playerList) {
                online.mes("[Announcement] $message", ChatType.Broadcast)
            }
        }

    private fun teleTo(cheat: Cheat) =
        with(cheat) {
            val target = findOnlinePlayer(args.joinToString(" "))
            if (target == null) {
                player.mes("That player is not online.")
                return
            }
            if (target == player) {
                player.mes("You are already at your own location.")
                return
            }
            val launched = protectedAccess.launch(player) { telejump(target.coords) }
            if (!launched) {
                player.mes("You cannot teleport right now.")
            }
        }

    private fun kick(cheat: Cheat) =
        with(cheat) {
            val target = findOnlinePlayer(args.joinToString(" "))
            if (target == null) {
                player.mes("That player is not online.")
                return
            }
            if (target == player) {
                player.mes("You cannot kick yourself.")
                return
            }
            target.mes("You have been kicked by an owner.")
            MiscOutput.logoutKicked(target)
            target.forceDisconnect()
            player.mes("Kicked ${target.displayName.ifBlank { target.username }}.")
        }

    private fun kill(cheat: Cheat) =
        with(cheat) {
            val target = findOnlinePlayer(args.joinToString(" "))
            if (target == null) {
                player.mes("That player is not online.")
                return
            }
            if (target.hitpoints <= 0) {
                player.mes("That player is already dead.")
                return
            }
            target.queueHit(
                delay = 1,
                type = HitType.Melee,
                damage = target.hitpoints,
                modifier = NoopPlayerHitModifier,
            )
            val name = target.displayName.ifBlank { target.username }
            player.mes("Queued lethal damage against $name.")
        }

    private fun shutdown(cheat: Cheat) =
        with(cheat) {
            if (args.size != 1) {
                player.mes("Use as ::shutdown 1-10")
                return
            }
            val minutes = args[0].toInt()
            if (minutes !in MIN_SHUTDOWN_MINUTES..MAX_SHUTDOWN_MINUTES) {
                player.mes("Shutdown delay must be between 1 and 10 minutes.")
                return
            }
            if (scheduledShutdown?.isDone == false) {
                player.mes("A server shutdown is already scheduled.")
                return
            }
            if (update.state != null) {
                player.mes("A server update or shutdown countdown is already active.")
                return
            }

            val cycles = minutes * CYCLES_PER_MINUTE
            update.startCountdown(cycles)
            for (online in playerList) {
                MiscOutput.updateRebootTimer(online, cycles)
                online.mes(
                    "The server will shut down in $minutes minute${if (minutes == 1) "" else "s"}.",
                    ChatType.Broadcast,
                )
            }
            scheduledShutdown =
                shutdownScheduler.schedule(
                    { SafeServiceExit.terminate() },
                    minutes.toLong(),
                    TimeUnit.MINUTES,
                )
        }

    private fun shutdownFiveSeconds(cheat: Cheat) =
        with(cheat) {
            if (args.isNotEmpty()) {
                player.mes("Use as ::shutdown5secondes")
                return
            }
            if (scheduledShutdown?.isDone == false) {
                player.mes("A server shutdown is already scheduled.")
                return
            }
            if (update.state != null) {
                player.mes("A server update or shutdown countdown is already active.")
                return
            }

            update.startCountdown(QUICK_SHUTDOWN_CYCLES)
            for (online in playerList) {
                MiscOutput.updateRebootTimer(online, QUICK_SHUTDOWN_CYCLES)
                online.mes("The server will shut down in 5 seconds.", ChatType.Broadcast)
            }
            scheduledShutdown =
                shutdownScheduler.schedule(
                    { SafeServiceExit.terminate() },
                    QUICK_SHUTDOWN_SECONDS.toLong(),
                    TimeUnit.SECONDS,
                )
        }

    private fun cancelShutdown(cheat: Cheat) =
        with(cheat) {
            val task = scheduledShutdown
            if (task == null || task.isDone) {
                player.mes("There is no scheduled server shutdown to cancel.")
                return
            }
            if (!task.cancel(false)) {
                player.mes("The server shutdown is already starting.")
                return
            }
            scheduledShutdown = null
            if (update.state is GameUpdate.State.Countdown) {
                update.clear()
            }
            for (online in playerList) {
                online.mes("The scheduled server shutdown has been cancelled.", ChatType.Broadcast)
            }
        }

    private fun findOnlinePlayer(name: String): Player? {
        val normalized = name.trim().replace('_', ' ')
        return playerList.firstOrNull {
            it.isValidTarget() &&
                (it.displayName.equals(normalized, ignoreCase = true) ||
                    it.username.replace('_', ' ').equals(normalized, ignoreCase = true))
        }
    }

    private fun setRank(cheat: Cheat) =
        with(cheat) {
            val username = args[0].lowercase()
            val rankName = args[1].lowercase()
            val targetModLevel =
                when (rankName) {
                    "admin" -> modLevelTypes[modlevels.admin]
                    "owner" -> modLevelTypes[modlevels.owner]
                    else -> {
                        player.mes("Rank must be either admin or owner.")
                        return
                    }
                }
            val issuerUid = player.uid
            db.request(
                request = { setAccountRank(username, rankName, realm.config.id, it) },
                response = {
                    handleSetRankResponse(
                        issuerUid,
                        username,
                        rankName,
                        targetModLevel,
                        it,
                    )
                },
            )
            player.mes("Rank update submitted for '$username'.")
        }

    private fun setAccountRank(
        username: String,
        rankName: String,
        realmId: Int,
        connection: DatabaseConnection,
    ): GameDbResult<Int> {
        val update =
            connection.prepareStatement(
                """
                    UPDATE accounts
                    SET modlevel = ?
                    WHERE lower(login_username) = ?
                        AND EXISTS (
                            SELECT 1 FROM characters
                            WHERE characters.account_id = accounts.id
                                AND characters.realm_id = ?
                        )
                """
                    .trimIndent()
            )
        update.use {
            it.setString(1, rankName)
            it.setString(2, username)
            it.setInt(3, realmId)
            return GameDbResult.Ok(it.executeUpdate())
        }
    }

    private fun handleSetRankResponse(
        issuerUid: PlayerUid,
        username: String,
        rankName: String,
        targetModLevel: UnpackedModLevelType,
        result: GameDbResult<Int>,
    ) {
        val issuer = issuerUid.resolve(playerList)
        if (result.isErr()) {
            issuer?.mes("Failed to update the account rank. Please try again later.")
            return
        }
        if (result.value == 0) {
            issuer?.mes("No account named '$username' exists in this realm.")
            return
        }
        val target = playerList.firstOrNull { it.username.equals(username, ignoreCase = true) }
        target?.modLevel = targetModLevel
        issuer?.mes("Set '$username' to $rankName.")
        if (target != null && target != issuer) {
            target.mes("Your account rank has been changed to $rankName. Reconnect to refresh it.")
        } else if (target != null) {
            target.mes("Your account rank is now $rankName. Reconnect to refresh it.")
        }
    }

    private fun mypos(cheat: Cheat) =
        with(cheat) {
            player.mes("${player.coords}:")
            player.mes("  ${ZoneKey.from(player.coords)} - ${ZoneGrid.from(player.coords)}")
            player.mes(
                "  ${MapSquareKey.from(player.coords)} - ${MapSquareGrid.from(player.coords)}"
            )
            player.mes("  BuildArea(${player.buildArea})")
        }

    private fun tele(cheat: Cheat) =
        with(cheat) {
            val args = if (args.size == 1) args[0].split(",") else args
            val level = args[0].toInt()
            val mx = args[1].toInt()
            val mz = args[2].toInt()
            val lx = args.getOrNull(3)?.toInt() ?: 0
            val lz = args.getOrNull(4)?.toInt() ?: 0
            val coords = CoordGrid(level, mx, mz, lx, lz)
            protectedAccess.launch(player) {
                player.mes("Teleported to $coords.")
                telejump(coords)
            }
        }

    private fun teleZone(cheat: Cheat) =
        with(cheat) {
            val args = if (args.size == 1) args[0].split(",") else args
            val zoneX = args[0].toInt()
            val zoneZ = args[1].toInt()
            val level = args[2].toInt()
            val coords = ZoneKey(zoneX, zoneZ, level).toCoords()
            protectedAccess.launch(player) {
                player.mes("Teleported to $coords.")
                telejump(coords)
            }
        }

    private fun anim(cheat: Cheat) =
        with(cheat) {
            val resolvedName = resolveTypeName(args.asTypeName(), names.seqs)
            val typeId = resolveArgTypeId(resolvedName, names.seqs)
            if (typeId == null) {
                player.mes("There is no seq mapped to: '$resolvedName'")
                return
            }
            val type = seqTypes[typeId]
            if (type == null) {
                player.mes("That seq does not exist: $typeId")
                return
            }
            player.anim(type)
            player.mes("Anim: '${type.internalName}' (priority=${type.priority})")
            logger.debug { "Anim: $type" }
        }

    private fun spotanim(cheat: Cheat) =
        with(cheat) {
            val (typeName, heightArg) = args.asTypeNameAndNumber(defaultNumber = 0)
            val resolvedName = resolveTypeName(typeName, names.spotanims)
            val typeId = resolveArgTypeId(resolvedName, names.spotanims)
            if (typeId == null) {
                player.mes("There is no spotanim mapped to: '$resolvedName'")
                return
            }
            val type = spotTypes[typeId]
            if (type == null) {
                player.mes("That spotanim does not exist: $typeId")
                return
            }
            val height = min(heightArg.toInt(), Short.MAX_VALUE.toInt())
            player.spotanim(type, delay = 0, height = height, slot = 0)
            player.mes("Spotanim: '${type.internalName}' (height=$height)")
            logger.debug { "Spotanim: $type" }
        }

    private fun locAdd(cheat: Cheat) =
        with(cheat) {
            val resolvedName = resolveTypeName(args[1], names.locs)
            val typeId = resolveArgTypeId(resolvedName, names.locs)
            if (typeId == null) {
                player.mes("There is no loc mapped to name: '$resolvedName'")
                return
            }
            val type = locTypes[typeId]
            if (type == null) {
                player.mes("That loc does not exist: $typeId")
                return
            }
            val duration = args[0].toInt()
            val angle = args.getOrNull(2)?.toInt() ?: LocAngle.West.id
            val shape = args.getOrNull(3)?.toInt() ?: LocShape.CentrepieceStraight.id
            val layer = LocLayerConstants.of(shape)
            val loc = LocInfo(layer, player.coords, LocEntity(type.id, shape, angle))
            locRepo.add(loc, duration)
            player.mes("Spawned loc '${type.internalName}' (duration: $duration cycles)")
            logger.debug { "Spawned loc: loc=$loc, type=$type" }
        }

    private fun locDel(cheat: Cheat) =
        with(cheat) {
            val zone = ZoneKey.from(player.coords)
            val locs = locRepo.findAll(zone).filter { it.coords == player.coords }.toList()
            if (locs.isEmpty()) {
                player.mes("No loc found on ${player.coords}")
                return
            }
            val duration = args[0].toInt()
            val shape = args.getOrNull(1)?.toIntOrNull() ?: LocShape.CentrepieceStraight.id
            val loc = locs.firstOrNull { it.shapeId == shape }
            if (loc == null) {
                player.mes("No loc with shape `${LocShape[shape]}` found on ${player.coords}")
                return
            }
            val type = locTypes[loc]
            locRepo.del(loc, duration)
            player.mes("Deleted loc `${type.internalName}` (duration: $duration cycles)")
            logger.debug { "Deleted loc: loc=$loc, type=$type" }
        }

    private fun npcAdd(cheat: Cheat) =
        with(cheat) {
            val duration = args[0].toInt()
            spawnNpc(player, args.drop(1).asTypeName(), duration)
        }

    private fun spawnNpc(cheat: Cheat) =
        with(cheat) {
            if (args.isEmpty()) {
                player.mes("Use as ::npc npc_id_or_name")
                return
            }
            spawnNpc(player, args.asTypeName(), Int.MAX_VALUE)
        }

    private fun spawnTempNpc(cheat: Cheat) =
        with(cheat) {
            if (args.isEmpty()) {
                player.mes("Use as ::tempnpc npc_id_or_name")
                return
            }
            val duration = Int.MAX_VALUE - mapClock.cycle
            spawnNpc(player, args.asTypeName(), duration)
        }

    private fun npcList(cheat: Cheat) = browseNpcList(cheat, temporary = false)

    private fun tempNpcList(cheat: Cheat) = browseNpcList(cheat, temporary = true)

    private fun browseNpcList(cheat: Cheat, temporary: Boolean) =
        with(cheat) {
            val types = npcTypes.values.sortedBy { it.id }
            if (types.isEmpty()) {
                player.mes("No NPC types are available in the loaded cache.")
                return
            }

            var search = if (args.isEmpty()) "" else args.asTypeName().trim().take(80)
            val temporaryDuration = Int.MAX_VALUE - mapClock.cycle
            val launched =
                protectedAccess.launch(player) {
                    if (search.isBlank()) {
                        search = stringDialog("Search NPCs by name or ID:").trim().take(80)
                    }
                    if (search.isNotBlank()) {
                        showNpcSearchResults(player, types, search)
                    }
                    var page = 0
                    while (true) {
                        val results = filterNpcTypes(types, search)
                        val pageCount =
                            max(1, (results.size + NPC_LIST_PAGE_SIZE - 1) / NPC_LIST_PAGE_SIZE)
                        page = page.coerceIn(0, pageCount - 1)
                        val start = page * NPC_LIST_PAGE_SIZE
                        val end = min(start + NPC_LIST_PAGE_SIZE, results.size)
                        val pageTypes = results.subList(start, end)
                        val choices = mutableListOf<String>()
                        val entryStart = choices.size
                        choices.addAll(pageTypes.map { "${it.id} - ${it.name.replace('|', '/')}" })
                        val entryEnd = choices.size
                        val previousIndex =
                            if (page > 0) {
                                choices.add("Previous page")
                                choices.lastIndex
                            } else {
                                -1
                            }
                        val nextIndex =
                            if (page < pageCount - 1) {
                                choices.add("Next page")
                                choices.lastIndex
                            } else {
                                -1
                            }
                        val clearIndex =
                            if (search.isNotBlank()) {
                                choices.add("Clear search")
                                choices.lastIndex
                            } else {
                                -1
                            }
                        choices.add("Close")

                        val selected =
                            menu(
                                title =
                                    if (search.isBlank()) {
                                        "${if (temporary) "Temp NPCs" else "NPC list"} " +
                                            "(${page + 1}/$pageCount)"
                                    } else {
                                        "${if (temporary) "Temp NPC" else "NPC"}: " +
                                            "${search.take(20)} (${page + 1}/$pageCount)"
                                    },
                                hotkeys = false,
                                choices = choices,
                            )
                        when {
                            selected == clearIndex -> {
                                search = ""
                                page = 0
                            }
                            selected in entryStart until entryEnd -> {
                                val type = pageTypes[selected - entryStart]
                                val duration = if (temporary) temporaryDuration else Int.MAX_VALUE
                                spawnNpc(player, type.id.toString(), duration)
                            }
                            selected == previousIndex -> page--
                            selected == nextIndex -> page++
                            else -> return@launch
                        }
                    }
                }
            if (!launched) {
                player.mes("You cannot open the NPC list right now.")
            }
        }

    private fun filterNpcTypes(
        types: List<UnpackedNpcType>,
        search: String,
    ) =
        if (search.isBlank()) {
            types
        } else {
            types.filter {
                it.id.toString().contains(search, ignoreCase = true) ||
                    it.name.contains(search, ignoreCase = true) ||
                    it.internalName?.contains(search, ignoreCase = true) == true
                }
            }

    private fun showNpcSearchResults(
            player: Player,
            types: List<UnpackedNpcType>,
            search: String,
    ) {
            val matches = filterNpcTypes(types, search)
            if (matches.isEmpty()) {
                player.mes("No NPCs found for '$search'.")
                return
            }
            player.mes("Found ${matches.size} NPC(s) for '$search':")
            matches.take(NPC_LIST_CHAT_RESULTS).forEach {
                player.mes("${it.name} (ID ${it.id})")
            }
            if (matches.size > NPC_LIST_CHAT_RESULTS) {
                player.mes("Browse the filtered NPC list for the remaining results.")
            }
    }

    private fun spawnNpc(player: Player, npcName: String, duration: Int) {
        val resolvedName = resolveTypeName(npcName, names.npcs)
        val typeId = resolveArgTypeId(resolvedName, names.npcs)
        if (typeId == null) {
            player.mes("There is no npc mapped to name: '$resolvedName'")
            return
        }
        val type = npcTypes[typeId]
        if (type == null) {
            player.mes("That npc does not exist: $typeId")
            return
        }
        val npc = Npc(type, player.coords)
        npc.mode = NpcMode.None
        npcRepo.add(npc, duration)
        val durationText = if (duration == Int.MAX_VALUE) "permanent spawn" else "duration: $duration cycles"
        player.mes("Spawned npc `${type.internalName}` ($durationText)")
    }

    private fun invAdd(cheat: Cheat) =
        with(cheat) {
            val (typeName, countArg) = args.asTypeNameAndNumber(defaultNumber = 1)
            val count = countArg.toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            spawnInvObj(player, typeName, count)
        }

    private fun item(cheat: Cheat) =
        with(cheat) {
            if (args.size < 2) {
                player.mes("Use as ::item item_id_or_name amount (1-${Int.MAX_VALUE})")
                return
            }
            val count = args.last().toLongOrNull()
            if (count == null || count !in 1..Int.MAX_VALUE.toLong()) {
                player.mes("Amount must be between 1 and ${Int.MAX_VALUE}.")
                return
            }
            val typeName = args.dropLast(1).asTypeName()
            spawnInvObj(player, typeName, count.toInt())
        }

    private fun spawnInvObj(player: Player, typeName: String, count: Int) {
        val normalizedName = typeName.replace("cert_", "")
        val resolvedName = resolveTypeName(normalizedName, names.objs)
        val typeId = resolveArgTypeId(resolvedName, names.objs)
        if (typeId == null) {
            player.mes("There is no obj mapped to name: '$resolvedName'")
            return
        }
        val type = objTypes[typeId]
        if (type == null) {
            player.mes("That obj does not exist: $typeId")
            return
        }
        val spawnCert = typeName.startsWith("cert_")
        val resolvedType = if (spawnCert && type.canCert) objTypes.getValue(type.certlink) else type
        val objName = type.internalName ?: type.name
        val spawned = player.invAdd(player.inv, resolvedType, count, strict = false)
        if (spawned.err is TransactionResult.RestrictedDummyitem) {
            player.mes("You can't spawn this item!")
            return
        }
        player.mes("Spawned inv obj `$objName` x ${spawned.completed().formatAmount}")
    }

    private fun invClear(cheat: Cheat) = with(cheat) { player.invClear(player.inv) }

    private fun setVarp(cheat: Cheat) =
        with(cheat) {
            val resolvedName = resolveTypeName(args[0], names.varps)
            val typeId = resolveArgTypeId(resolvedName, names.varps)
            if (typeId == null) {
                player.mes("There is no varp mapped to name: '$resolvedName'")
                return
            }
            val type = varpTypes[typeId]
            if (type == null) {
                player.mes("That varp does not exist: $typeId")
                return
            }
            val value = args[1].toInt()
            player.vars.backing[type.id] = value
            player.resyncVar(type)
            player.mes("Set varp '${type.internalName}' to value: ${player.vars[type]}")
        }

    private fun setVarBit(cheat: Cheat) =
        with(cheat) {
            val resolvedName = resolveTypeName(args[0], names.varbits)
            val typeId = resolveArgTypeId(resolvedName, names.varbits)
            if (typeId == null) {
                player.mes("There is no varbit mapped to name: '$resolvedName'")
                return
            }
            val type = varBitTypes[typeId]
            if (type == null) {
                player.mes("That varbit does not exist: $typeId")
                return
            }
            val value = args[1].toInt()
            VarPlayerIntMapSetter.set(player, type, value)
            player.mes("Set varbit '${type.internalName}' to value: ${player.vars[type]}")
        }

    @OptIn(InternalApi::class)
    private fun Player.setStatLevels(level: Int) {
        val xp = PlayerSkillXPTable.getXPFromLevel(level)
        for (stat in statTypes.values) {
            val baseLevel = statMap.getBaseLevel(stat)
            val targetLevel = max(stat.minLevel, level)
            if (baseLevel > targetLevel) {
                statRevert(stat, targetLevel, xp)
                continue
            }
            val xpDelta = xp - statMap.getXP(stat)
            statMap.setCurrentLevel(stat, targetLevel.toByte())
            statAdvance(stat, xpDelta.toDouble(), rate = 1.0)
        }
    }

    // There is, by design, no helper function to decrease stat xp, as xp reduction is not a
    // standard operation in normal gameplay.
    @OptIn(InternalApi::class)
    private fun Player.statRevert(stat: StatType, targetLevel: Int, targetXp: Int) {
        statMap.setCurrentLevel(stat, statMap.getBaseLevel(stat))
        val levelDelta = stat(stat) - targetLevel
        require(levelDelta > 0) { "This function can only be used to reduce stat levels." }
        statMap.setXP(stat, targetXp)
        statMap.setBaseLevel(stat, targetLevel.toByte())
        statSub(stat, constant = levelDelta, percent = 0)
        appearance.combatLevel = PlayerSkillXP.calculateCombatLevel(this)
        PlayerInterfaceUpdates.updateCombatLevel(this)
    }

    private fun reboot(cheat: Cheat) {
        logger.info { "Reboot initiated by '${cheat.player.username}'." }
        SafeServiceExit.terminate()
    }

    private fun slowReboot(cheat: Cheat) =
        with(cheat) {
            val cycles = min(args[0].toInt(), 65535)
            if (cycles <= 0) {
                update.clear()
                return@with
            }
            update.startCountdown(cycles)
            for (p in playerList) {
                MiscOutput.updateRebootTimer(p, cycles)
            }
        }

    private fun resolveArgTypeId(arg: String, names: Map<String, Int>): Int? {
        val argAsInt = arg.toIntOrNull()
        if (argAsInt != null) {
            return argAsInt
        }
        val sanitized = arg.replace("-", "_")
        return names[sanitized]
    }

    private fun resolveTypeName(name: String, names: Map<String, Int>): String =
        when {
            name in names -> name
            name.toIntOrNull() != null -> name
            else -> findClosestNameMatch(name, names.keys) ?: name
        }

    private fun List<String>.asTypeNameAndNumber(defaultNumber: Number): Pair<String, String> =
        if (size > 1 && last().toLongOrNull() != null) {
            dropLast(1).joinToString("_") to last()
        } else {
            joinToString("_") to defaultNumber.toString()
        }

    private fun List<String>.asTypeName(): String = joinToString("_")

    private fun findClosestNameMatch(input: String, names: Iterable<String>): String? {
        val normalizedInput = input.replace("_", " ")

        var bestMatchScore = 0.0f
        var bestMatchName: String? = null
        for (name in names) {
            val score = levenshteinMetric.compare(normalizedInput, name.replace("_", " "))
            if (score > bestMatchScore) {
                bestMatchScore = score
                bestMatchName = name
            }
        }

        return if (bestMatchScore >= 0.5) bestMatchName else null
    }

    private companion object {
        const val CYCLES_PER_MINUTE = 100
        const val QUICK_SHUTDOWN_SECONDS = 5
        const val QUICK_SHUTDOWN_CYCLES = 9
        const val MIN_SHUTDOWN_MINUTES = 1
        const val MAX_SHUTDOWN_MINUTES = 10
        const val MAX_WHO_RESULTS = 20
        const val MAX_ANNOUNCEMENT_LENGTH = 120
        const val NPC_LIST_PAGE_SIZE = 115
        const val NPC_LIST_CHAT_RESULTS = 5
        val shutdownScheduler =
            Executors.newSingleThreadScheduledExecutor { task ->
                Thread(task, "OwnerShutdownTimer").apply { isDaemon = true }
            }
    }
}
