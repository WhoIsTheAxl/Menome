-- T/Global shim (engine_base helper not shipped in this bundle)
Global = Global or {}
function T(tb, key, value)
    local ret = tb[key]
    if ret ~= nil then
        return value or ret
    end
    if value == nil then
        value = {}
    end
    tb[key] = value
    return value
end

local function SLOG(msg, level)
    if HostApi and HostApi.log then pcall(HostApi.log, tostring(msg), level or 0) end
end

local GameTeam = require "game.data.GameTeam"
---@type RecentPlayUtil
local RecentPlayUtil = T(Global, "RecentPlayUtil")
---@type QualifyingHelper
local QualifyingHelper = T(Global, "QualifyingHelper")
---@type SRankUtil
local SRankUtil = T(Global, "SRankUtil")
---@type CreditScoreUtil
local CreditScoreUtil = T(Global, "CreditScoreUtil")
---@type SGameLicense
local SGameLicense = T(Global, "SGameLicense")
---@type SGamePass
local SGamePass = T(Global, "SGamePass")
---@type TaskUtil
local TaskUtil = T(Global, "TaskUtil")
---@type GameStateReport
local GameStateReport = T(Global, "GameStateReport")
---@type GainsConfig
local GainsConfig = T(Global, "GainsConfig")
---@type GameMsgServer
local GameMsgServer = T(Global, "GameMsgServer")
---@type BackHallManager
local BackHallManager = T(Global, "BackHallManager")
---@type ReconnectUtil
local ReconnectUtil = T(Global, "ReconnectUtil")
CanBreakBedTime = 0
---@class GameMatch
GameMatch = {}
GameMatch.Status = {
    WaitingPlayer = 1,
    GameRunning = 2,
    GameOver = 3,
}
---@type GameTeam[]
GameMatch.Teams = {}
GameMatch.curStatus = GameMatch.Status.WaitingPlayer
GameMatch.startServerTime = os.time()
GameMatch.startGameTime = os.time()
GameMatch.startGamePlayer = 0

local checkDisconnectInterval = 30
local maxDisconnectTime = 15

function GameMatch:init()
    SLOG("GameMatch:init ENTRY", 1)
    isGameStart = false
    isGameEnd = false
    ---init teams
    local teams = TeamConfig:getTeams()
    for _, config in pairs(teams) do
        local team = GameTeam.new(config, TeamColor:getTeamColor(config.id))
        GameMatch.Teams[config.id] = team
    end
    WaitingPlayerTask:start()
    TreasureChallenge:setSeasonRefreshTimer()
    GameMatch.startServerTime = os.time()
    --GameStateReport:reportGameInit()
    SLOG("GameMatch:init EXIT", 1)
end

---创建出未成功登陆的AI玩家暂时先代替玩家
function GameMatch:createUnLoginPlayerAI()
    local infoList = GameInfoManager:getAllPlayerInfo()
    for userId, info in pairs(infoList) do
        userId = tonumber(userId)
        if not PlayerManager:getPlayerByUserId2(userId) and PlayerManager:getPlayerCount2() < PlayerManager:getRoomMaxPlayer() then
            local attr = GameServer:getRoomManager():getUserAttrInfo(userId)
            if attr then
                local teamId = info:getValue("teamId", true)
                AITeamManager:newAi(0, teamId, userId, attr.name)
            end
        end
    end
end

function GameMatch:startMatch()
    SLOG("GameMatch:startMatch ENTRY", 1)
    ServerHelper.putBoolPrefs("DisableRemovePlayer", true)
    isGameStart = true
    self.curStatus = GameMatch.Status.GameRunning
    self.startGameTime = os.time()
    self.startGamePlayer = SettlementManager:getPlayerCount()
    self.startAIPlayer = 0
    self.player_hollow_die_count = 0
    self.ai_hollow_die_count = 0
    TaskUtil:initTeamPlayWithRecord()
    for _, player in pairs(PlayerManager:getPlayers()) do
        if PlayerManager:isAIPlayer(player) then
            self.startAIPlayer = self.startAIPlayer + 1
        end
    end

    self:createUnLoginPlayerAI()
    ---调整队伍
    GameInfoManager.Instance():adjustTeam()
    ---不让玩家进入
    HostApi.sendStartGame(PlayerManager:getPlayerCount())
    GainsConfig:onGameStart()
    GameStore:updateTabStatus()
    local players = PlayerManager:getPlayers2()
    for _, player in pairs(players) do
        player:setShowName(player:buildShowName())
        ---回满血
        player:setHealth(player:getMaxHealth())
        player:sendPacket({
            pid = "SyncStartGameTime",
            startGameTime = self.startGameTime
        })
        if player:checkReady() then
            player:onSpawnInGame(Define.INIT_PLAYER_ITEM_TYPE.GAME_START)
            CommonPacketSender:sendGameStart(player)
            GamePacketSender:sendGameConfig(player)
            if PersonalTitleHelper then
                PersonalTitleHelper:showCurrTitle(player)
            end
        end
        CreditScoreUtil:onMatchStart(player, self.startGameTime)
        Plugins.CallTargetPluginFunc("imbue", "onPlayerReady", player)
        Plugins.CallTargetPluginFunc("effigy", "onPlayerReady", player)
        --ServerReportEvent.match_room(player)
        player.info:setValue(Define.BattleAttr.GameStartTime, self.startGameTime)
    end

    local watchers = PlayerManager:getWatchers()
    for _, watcher in pairs(watchers) do
        if watcher:checkReady() then
            CommonPacketSender:sendGameStartToWatcher(watcher)
        end
    end

    RewardManager:startGame()
    RecentPlayUtil:recordGamePlayer()

    if GameMatch:getLifeTeams() <= 1 then
        GameMsgServer:sendSystemTipToAll(IMessages:msgGameOverByLittle())
        self:endMatch()
    else
        GameMsgServer:sendSystemTipToAll(IMessages:msgGameStart())
        GameTimeTask:start()
    end

    PropBlockConfig:createBedProtect()

    if PlayerManager:getPlayerCount() ~= 16 or GameConfig.startPlayers ~= 16 or SettlementManager:getPlayerCount() ~= 16 then
        print("PlayerManager:getPlayerCount()", PlayerManager:getPlayerCount())
        print("GameConfig.startPlayers", GameConfig.startPlayers)
        print("SettlementManager:getPlayerCount()", SettlementManager:getPlayerCount())
    end
    if Plugins.IsLoaded("game_gift") then
        ---@type SGameGiftMgr
        local SGameGiftMgr = T(Global, "SGameGiftMgr")
        SGameGiftMgr:init()
    end
    Events.StartGameEvent:invoke()
    CanBreakBedTime = os.time() + GameConfig.BedProtectTime
    self:setAllPlayerStartGame()
    SLOG("GameMatch:startMatch EXIT", 1)
end

function GameMatch:endMatch()
    SLOG("GameMatch:endMatch ENTRY", 1)
    isGameEnd = true
    if GameConfig and GameConfig.gameTime then
        HostApi.log("endMatch " .. GameConfig.gameTime)
    end
    self.curStatus = GameMatch.Status.GameOver
    GameTimeTask:pureStop()

    local finalWin = true
    local winner = 0

    if GameMatch:getLifeTeams() > 1 then
        finalWin = false
    end

    local winTeam

    for _, team in pairs(self.Teams) do
        if finalWin and team:isDeath() == false then
            winTeam = team
            winner = team.id
        end
    end
    SettlementManager:updateFinalSettlement(winner)

    if finalWin and winTeam ~= nil then
        local players = PlayerManager:getPlayers()
        for _, player in pairs(players) do
            GameMsgServer:sendSystemTipToPlayer(player.userId, IMessages:msgWinnerInfo(winTeam:getDisplayName(player:getLanguage())))
            if player.teamId == winner then
                SurveyManager:onGameEnd(player)
            end
        end
    else
        GameMsgServer:sendSystemTipToAll(IMessages:msgNoWinner(1))
    end
    AIManager:onGameOver()
    HostApi.sendPlaySound(0, 10003)
    GameOverTask:start()
    ServerReportEvent.server_game_end()
    ServerReportEvent.game_segment_details()
    if Plugins.IsLoaded("game_gift") then
        ---@type SGameGiftMgr
        local SGameGiftMgr = T(Global, "SGameGiftMgr")
        SGameGiftMgr:onGameEnd()
    end
    Plugins.CallTargetPluginFunc("play_again", "onGameEnd")
    Events.EndGameEvent:invoke()
    self:setAllPlayerStartGame()
    SLOG("GameMatch:endMatch EXIT", 1)
end

function GameMatch:cleanPlayer()
    if SpecialMode:moduleInfo(Define.ModeLimiterType.HaveReferee) and Plugins.IsLoaded("contest") then
        local watchers = PlayerManager:getWatchers()
        for _, watcher in pairs(watchers) do
            if watcher and watcher.userId then
                GamePacketSender:S2CNotificationWatcherLeave(watcher.userId, true)
            end
        end
    end
    self:doReport()
    ---@type GamePlayer[]
    local players = PlayerManager:getPlayers()
    for _, player in pairs(players) do
        BackHallManager:addPlayer(player)
    end
end

function GameMatch:doReport()
    ---@type GamePlayer[]
    local players = PlayerManager:getPlayers()
    for _, player in pairs(players) do
        player:onQuit()
    end
    SRankUtil:tryReport()
    GameServer:closeServer()
end

function GameMatch:getLifeTeams()
    local lifeTeam = 0
    for _, team in pairs(self.Teams) do
        if team:isDeath() == false then
            lifeTeam = lifeTeam + 1
        end
    end
    return lifeTeam
end

function GameMatch:getRealLifeTeams()
    local lifeTeam = 0
    for _, team in pairs(self.Teams) do
        if team.realLife then
            lifeTeam = lifeTeam + 1
        end
    end
    return lifeTeam
end

function GameMatch:ifGameOver()
    if not isGameStart or isGameEnd then
        return
    end
    local lifeTeam = self:getLifeTeams()
    if lifeTeam <= 1 then
        self:endMatch()
    end
end

---@param player GamePlayer
local function tryRespawn(player)
    if player:canUseCross() then
        player:rebirthWithCross()
    else
        local time = player:getRespawnTime()
        HostApi.sendKeepItemAndReviveCountDown(player.rakssid, time, 1)
        RespawnHelper.addRespawnCountdown(player, time)
    end
end

---@param player GamePlayer
function GameMatch:onPlayerDie(player, killerInfo)
    player.isKeepItem = false
    player.canRebirthWithoutBed = false
    player.canDeathWithoutDrop = false
    if not player.team or not player.isLife then
        return
    end
    if player.damageType == "outOfWorld" and not killerInfo then
        if PlayerManager:isAIPlayer(player) then
            self.ai_hollow_die_count = (self.ai_hollow_die_count or 0) + 1
        else
            self.player_hollow_die_count = (self.player_hollow_die_count or 0) + 1
        end
    end

    Plugins.CallTargetPluginFunc("imbue", "onPlayerDie", player)
    SystemWorld:emit("onPlayerDie", player)
    local armor = player:getCurArmor()
    if player:canUseCross() then
        player.rebirthPos = player:findRebirthPos()
        player.isKeepItem = true
        player.canRebirthWithoutBed = true
        player.canDeathWithoutDrop = true
    end
    if player.team.isHaveBed then
        if not player.isKeepItem then
            RespawnPrivilege:onShowBuyKeepItem(player, killerInfo, armor)
        else
            tryRespawn(player)
        end
        local time = player:getRespawnTime()
        PacketSender:broadCastPidPacket({
            pid = "onPlayerTryRespawn",
            teamId = player.teamId,
            userId = player.userId,
            time = time
        })
        return
    end
    player.realLife = false
    if player.team:getRealLifePlayerCount() == 0 and not player.canRebirthWithoutBed then
        ---没有队友存活，直接死亡，同时杀死弹出弹窗等待复活中的对友
        for _, teammate in pairs(player.team.playerList) do
            teammate:onDie()
        end
        if SpecialMode:isInPinnacleGame(GameConfig.specialModeId) then
            GamePacketSender:sendPeakLoseStatement(player, killerInfo, armor)
        end
    else
        ---有队友存活，弹出购买复活弹窗
        local ai = AIManager:getAIByRakssid(player.rakssid)
        if ai ~= nil then
            ---AI不选择复活
            ai.luaPlayer:onDie()
        else
            if player.isDisconnect then
                ---掉线直接选择死亡
                player:onDie()
            else
                if player.canRebirthWithoutBed then
                    tryRespawn(player)
                else
                    RespawnPrivilege:onShowBuyRespawn(player, killerInfo, armor)
                end
            end
        end
    end
    GameMatch:ifGameOver()
end

---@param player GamePlayer
function GameMatch:onPlayerQuit(player)
    RecentPlayUtil:updateRecentPlayRecord(player)
    QualifyingHelper:onPlayerLogout(player)
    TreasureChallenge:onPlayerLogout(player)
    SGameLicense:onPlayerLogout(player)
    SGamePass:onPlayerLogout(player)
    player:onLogout()
    player:onQuit()
    local ai = AIManager:getAIByRakssid(player.rakssid)
    if ai then
        ai:onLogout()
    end
end

local function getShrinkSpeed(MaxPos, MinPos, time)
    local SOPos = VectorUtil.sub3(MaxPos, MinPos)
    return VectorUtil.newVector3(SOPos.x / time , SOPos.y / time, SOPos.z / time)
end

local function showServerMovementAreaInfo(player)
    local minPos = GameConfig.MovementArea:getMinPos()
    local maxPos = GameConfig.MovementArea:getMaxPos()
    player:sendPacket({
        pid = "showToast",
        isCenter = true,
        content = "当前范围(x:y:z)" .. " min  " .. VectorUtil.hashVector3(minPos) .. "  max  " .. VectorUtil.hashVector3(maxPos) .. " 当前位置  " .. VectorUtil.hashVector3(player:getPosition()),
        time = 2000
    })
end

local function syncMovementArea(player, ticks)
    player:sendPacket({
        pid = "S2CMovementArea",
        curGameTime = ticks,
        poisonCircleImage = GameConfig.poisonCircleImage,
        movementAreaReduceTime = GameConfig.movementAreaReduceTime,
        finalMovementAreaStart = GameConfig.finalMovementAreaStart,
        finalMovementAreaEnd = GameConfig.finalMovementAreaEnd,
        movementAreaStart = GameConfig.movementAreaStart,
        movementAreaEnd = GameConfig.movementAreaEnd,
    })
end

function GameMatch:checkInArea(ticks)
    if not GameConfig.MovementArea then
        return
    end
    if GameConfig.movementAreaReduceTime and not self.movementAreaShrinkFinish then
        ---缩圈
        if GameConfig.movementAreaReduceTime <= ticks then
            GameConfig.MovementArea:initByPos(GameConfig.finalMovementAreaStart, GameConfig.finalMovementAreaEnd)
            self.movementAreaShrinkFinish = true
        else
            if not self.sShrinkSpeed or not self.eShrinkSpeed then
                self.sShrinkSpeed = getShrinkSpeed(GameConfig.movementAreaStart, GameConfig.finalMovementAreaStart, GameConfig.movementAreaReduceTime)
                self.eShrinkSpeed = getShrinkSpeed(GameConfig.movementAreaEnd, GameConfig.finalMovementAreaEnd, GameConfig.movementAreaReduceTime)
            end
            local sov3 = VectorUtil.newVector3(self.sShrinkSpeed.x * ticks, self.sShrinkSpeed.y * ticks, self.sShrinkSpeed.z * ticks )
            local eov3 = VectorUtil.newVector3(self.eShrinkSpeed.x * ticks, self.eShrinkSpeed.y * ticks, self.eShrinkSpeed.z * ticks )
            GameConfig.MovementArea:initByPos(VectorUtil.sub3i(GameConfig.movementAreaStart, sov3), VectorUtil.sub3i(GameConfig.movementAreaEnd, eov3))
        end
    end
    local players = PlayerManager:getPlayers2()
    ---@param player GamePlayer
    for _, player in pairs(players) do
        local inArea = false
        if not player:isDead() and not GameConfig.MovementArea:inArea(player:getPosition()) then
            ---提示
            GameMsgServer:sendSystemTipToPlayer(player.userId, Messages:msgOutOfArea())
            if not player.info:getBoolValue("isGliding") then
                player:subHealth(GameConfig.outOfAreaHurt)
            end
            inArea = true
        end
        if player and player.showCurMovementArea then
            showServerMovementAreaInfo(player)
        end
        if GameConfig.movementAreaReduceTime and player and not player.alreadySyncMovementArea then
            syncMovementArea(player, ticks)
            player.alreadySyncMovementArea = true
        end
    end
end

function GameMatch:checkDisconnectPlayer(ticks)
    if not isGameStart or isGameEnd then
        return
    end
    if ticks % checkDisconnectInterval == 0 then
        local droppedPlayers = ReconnectUtil:getDroppedPlayers()
        for _, player in pairs(droppedPlayers) do
            if player.disconnectTime ~= 0 and os.time() - player.disconnectTime > maxDisconnectTime then
                if player.isLife and player.team and not player.team:isDeath() and not player.team.isHaveBed then
                    local onlineSurvivalCount = player.team:getOnlineSurvivalPlayerCount()
                    if onlineSurvivalCount == 0 then
                        player:subHealth(9999)
                    end
                end
            end
        end
    end
end

function GameMatch:getTeamIsLife(teamId)
    local team = self.Teams[teamId]
    if not team then
        return false
    end
    return not team:isDeath()
end

function GameMatch:setAllPlayerStartGame()
    local players = PlayerManager:getPlayers2()
    for _, player in pairs(players) do
        player:setGameState()
    end
end

function GameMatch:getRealPlayerCount()
    local count = 0
    local players = PlayerManager:getPlayers2()
    for _, player in pairs(players) do
        if not PlayerManager:isAIPlayer(player) then
            count = count + 1
        end
    end
    return count
end

return GameMatch
