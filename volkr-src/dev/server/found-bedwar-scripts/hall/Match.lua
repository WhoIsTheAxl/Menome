Global = Global or {}
function T(tb, key, value)
    local ret = tb[key]
    if ret ~= nil then return value or ret end
    if value == nil then value = {} end
    tb[key] = value
    return value
end

local QualifyingHelper = T(Global, "QualifyingHelper")

GameMatch = {}

function GameMatch:initMatch()
    GameTimeTask:start()
    TreasureChallenge:setSeasonRefreshTimer()
end

function GameMatch:onTick(ticks)
    self:onRestoreHealth(ticks)
end

---@param player HallPlayer
function GameMatch:onPlayerQuit(player)
    local time = os.time() - player.login_time
    player.day_play_time = player.day_play_time + time
    TreasureChallenge:onPlayerLogout(player)
    QualifyingHelper:onPlayerLogout(player)
    player:onLogout()
end

function GameMatch:onRestoreHealth(ticks)
    local players = PlayerManager:getPlayers()
    for _, player in pairs(players or {}) do
        player:onRestoreHealth()
    end
end

return GameMatch
