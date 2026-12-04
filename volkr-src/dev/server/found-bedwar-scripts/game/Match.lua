-- GameMatch: BedWars match flow (team setup, beds, PvP toggle, win/lose).
-- Implements the documented BedWars round: teams + beds from TeamConfig,
-- grace-period PvP toggle, bed destruction, respawn purchase tiers,
-- elimination and last-team-standing victory.
GameMatch = GameMatch or {}
local M = GameMatch

M.Teams = M.Teams or {}
M.beds = M.beds or {}
M.respawnCounts = M.respawnCounts or {}
M.allowPvp = false
M.started = false
M.gameOver = false
M.winnerTeam = nil
M.prepareTime = 20
M.gameTime = 1200
M.gameOverTime = 20

local function SLOG(msg, level)
    if HostApi and HostApi.log then pcall(HostApi.log, tostring(msg), level or 0) end
end
local function safe(name, fn)
    local ok, err = pcall(fn)
    if not ok then SLOG("GameMatch." .. name .. " failed: " .. tostring(err), 2) end
    return ok, err
end
local function get(t, k, default)
    if type(t) == "table" and t[k] ~= nil then return t[k] end
    return default
end
local function argsStr(...)
    local n = select("#", ...)
    local parts = {}
    for i = 1, n do
        parts[i] = tostring(select(i, ...))
    end
    return table.concat(parts, ", ")
end

function M:setupTeams()
    safe("setupTeams", function()
        local TC = _G.TeamConfig
        if TC and type(TC.Teams) == "table" then
            for id, t in pairs(TC.Teams) do
                M.Teams[id] = M.Teams[id] or {}
                local team = M.Teams[id]
                team.id = id
                team.name = get(t, "name", "Team " .. tostring(id))
                team.initPos = get(t, "initPos", team.initPos)
                team.bedPos = get(t, "bedPos", team.bedPos)
                team.bedYaw = get(t, "bedYaw", team.bedYaw or 0)
                team.clothBlockId = get(t, "clothBlockId", team.clothBlockId or 35)
                team.homeArea = get(t, "homeArea", team.homeArea)
                team.cannotPlaceBlock = get(t, "cannotPlaceBlock", team.cannotPlaceBlock)
                team.resourcePointId = get(t, "resourcePointId", team.resourcePointId)
                team.alive = true
                team.players = team.players or {}
                M.beds[id] = true
                team.bedAlive = true
            end
            if type(TC.getTeamCount) == "function" then
                SLOG("GameMatch: teamCount=" .. tostring(TC:getTeamCount()), 0)
            end
        end
        if next(M.Teams) == nil then
            for i = 1, 4 do
                M.Teams[i] = { id = i, name = "Team " .. i, alive = true, players = {}, bedAlive = true }
                M.beds[i] = true
            end
            SLOG("GameMatch: using default 4-team scaffold", 1)
        end
    end)
end

function M:initBeds()
    safe("initBeds", function()
        for id, team in pairs(M.Teams) do
            M.beds[id] = true
            team.bedAlive = true
            if team.bedPos then
                safe("placeBed " .. tostring(id), function()
                    if GameServer and GameServer.placeBed then
                        GameServer:placeBed(id, team.bedPos)
                    end
                end)
            end
        end
        local n = 0
        for _ in pairs(M.Teams) do n = n + 1 end
        SLOG("GameMatch: beds initialized for " .. tostring(n) .. " teams", 0)
    end)
end

function M:setAllowPvp(value)
    M.allowPvp = (value == true)
    SLOG("GameMatch: allowPvp=" .. tostring(M.allowPvp), 0)
    safe("setAllowPvp delegate", function()
        local TC = _G.TeamConfig
        if type(TC) == "table" then TC.allowPvp = M.allowPvp end
    end)
end

function M:init()
    SLOG("GameMatch:init ENTRY", 1)
    M.Teams = M.Teams or {}
    M.beds = M.beds or {}
    M.respawnCounts = M.respawnCounts or {}
    M.allowPvp = false
    M.started = false
    M.gameOver = false
    M.winnerTeam = nil
    safe("init setupTeams", function() M:setupTeams() end)
    safe("init initBeds", function() M:initBeds() end)
    SLOG("GameMatch:init (BedWars match flow) done", 0)
    SLOG("GameMatch:init EXIT", 1)
end

function M:initMatch()
    M:init()
    SLOG("GameMatch:initMatch (hall) done", 0)
end

function M:onGameInit(config)
    safe("onGameInit", function()
        M:init()
        if type(config) == "table" then
            if config.prepareTime then M.prepareTime = config.prepareTime end
            if config.gameTime then M.gameTime = config.gameTime end
            if config.gameOverTime then M.gameOverTime = config.gameOverTime end
        end
        safe("read GameConfig", function()
            local GC = _G.GameConfig
            if type(GC) == "table" then
                if GC.prepareTime then M.prepareTime = GC.prepareTime end
                if GC.gameTime then M.gameTime = GC.gameTime end
                if GC.mapId then M.mapId = GC.mapId end
            end
        end)
    end)
end

function M:onGameStart()
    SLOG("GameMatch:onGameStart ENTRY", 1)
    safe("onGameStart", function()
        M.started = true
        M:setAllowPvp(false)
        SLOG("GameMatch: game started, prepareTime=" .. tostring(M.prepareTime), 0)
    end)
    SLOG("GameMatch:onGameStart EXIT", 1)
end

function M:enablePvp()
    M:setAllowPvp(true)
    SLOG("GameMatch: PvP enabled", 0)
end

function M:playerTeam(playerId)
    for id, team in pairs(M.Teams) do
        if type(team.players) == "table" then
            for _, pid in ipairs(team.players) do
                if pid == playerId then return id end
            end
        end
    end
    return nil
end

function M:destroyBed(teamId)
    SLOG("GameMatch:destroyBed ENTRY teamId=" .. tostring(teamId), 1)
    safe("destroyBed", function()
        if M.beds[teamId] == nil then return end
        M.beds[teamId] = false
        if M.Teams[teamId] then M.Teams[teamId].bedAlive = false end
        SLOG("GameMatch: bed destroyed for team " .. tostring(teamId), 1)
        safe("notify bed destroyed", function()
            if GamePacketSender and GamePacketSender.sendBedDestroyed then
                GamePacketSender:sendBedDestroyed(teamId)
            end
        end)
        M:checkWinCondition()
    end)
    SLOG("GameMatch:destroyBed EXIT teamId=" .. tostring(teamId), 1)
end

function M:destroyAllBeds()
    safe("destroyAllBeds", function()
        for id, _ in pairs(M.Teams) do M:destroyBed(id) end
    end)
end

function M:onPlayerDeath(playerId, killerId)
    SLOG("GameMatch:onPlayerDeath ENTRY playerId=" .. tostring(playerId) .. " killerId=" .. tostring(killerId), 1)
    safe("onPlayerDeath", function()
        M.respawnCounts[playerId] = (M.respawnCounts[playerId] or 0) + 1
        local count = M.respawnCounts[playerId]
        local teamId = M:playerTeam(playerId)
        local bedAlive = (teamId ~= nil and M.beds[teamId] == true)
        SLOG("GameMatch: player " .. tostring(playerId) .. " died, bedAlive=" .. tostring(bedAlive) .. " respawnCount=" .. tostring(count), 0)
        safe("send BuyRespawn", function()
            if GamePacketSender and GamePacketSender.sendBuyRespawn then
                local tiers = { {time=10, price=5}, {time=10, price=5}, {time=10, price=5},
                                {time=10, price=10}, {time=10, price=10},
                                {time=10, price=30} }
                local tier = tiers[count] or tiers[#tiers]
                GamePacketSender:sendBuyRespawn(playerId, tier.time, tier.price)
            end
        end)
        if not bedAlive then
            M:eliminatePlayer(playerId)
        end
    end)
    SLOG("GameMatch:onPlayerDeath EXIT playerId=" .. tostring(playerId), 1)
end

function M:eliminatePlayer(playerId)
    safe("eliminatePlayer", function()
        SLOG("GameMatch: eliminating player " .. tostring(playerId), 1)
        for id, team in pairs(M.Teams) do
            if type(team.players) == "table" then
                for i = #team.players, 1, -1 do
                    if team.players[i] == playerId then table.remove(team.players, i) end
                end
            end
        end
        M:checkWinCondition()
    end)
end

function M:checkWinCondition()
    SLOG("GameMatch:checkWinCondition ENTRY", 1)
    safe("checkWinCondition", function()
        if M.gameOver then return end
        local aliveTeams = {}
        for id, team in pairs(M.Teams) do
            local bedAlive = (M.beds[id] == true)
            local hasPlayers = (type(team.players) == "table" and #team.players > 0)
            if bedAlive or hasPlayers then
                table.insert(aliveTeams, id)
            end
        end
        if #aliveTeams <= 1 then
            M.gameOver = true
            M.winnerTeam = aliveTeams[1]
            SLOG("GameMatch: game over, winner=" .. tostring(M.winnerTeam), 0)
            safe("trigger match end", function()
                if GameEvents and GameEvents.trigger then
                    GameEvents:trigger(20, M.winnerTeam)
                elseif HostApi and HostApi.triggerGameAction then
                    HostApi:triggerGameAction(20, M.winnerTeam)
                end
            end)
        end
    end)
    SLOG("GameMatch:checkWinCondition EXIT", 1)
end

function M:onPlayerJoin(playerId, teamId)
    safe("onPlayerJoin", function()
        teamId = teamId or 1
        M.Teams[teamId] = M.Teams[teamId] or { id = teamId, name = "Team " .. teamId, alive = true, players = {}, bedAlive = true }
        M.Teams[teamId].players = M.Teams[teamId].players or {}
        table.insert(M.Teams[teamId].players, playerId)
        M.beds[teamId] = (M.beds[teamId] ~= false)
        SLOG("GameMatch: player " .. tostring(playerId) .. " joined team " .. tostring(teamId), 0)
    end)
end

function M:onPlayerLeave(playerId)
    safe("onPlayerLeave", function()
        M:eliminatePlayer(playerId)
    end)
end

function M:isPvpAllowed() return M.allowPvp == true end
function M:isGameOver() return M.gameOver == true end
function M:getWinner() return M.winnerTeam end

function M:stop()
    M.started = false
    M.gameOver = true
    SLOG("GameMatch: stopped", 0)
end

local mt = { __index = function(t, k)
    if rawget(t, k) == nil then
        local f = function(self, ...)
            SLOG("GameMatch." .. tostring(k) .. " called (no-op sink) args=[" .. argsStr(...) .. "]", 1)
            return self
        end
        rawset(t, k, f)
        return f
    end
    return rawget(t, k)
end }
setmetatable(M, mt)

_G["GameMatch"] = M
_G["Match"] = M
return M