package.path = package.path .. ';..\\\\?.lua';

local function SLOG(msg, level)
    if HostApi and HostApi.log then
        pcall(HostApi.log, tostring(msg), level or 0)
    else
        print("[Menome] " .. tostring(msg))
    end
end

SLOG("ScriptMain: registering GameInitEvent callback", 0)

local ok, err = pcall(function()
    BaseListener.registerCallBack(GameInitEvent, function(config)
        SLOG("ScriptMain: GameInitEvent fired, GameType=" .. tostring(GameType), 0)
        local ok2, e2 = pcall(function()
            if GameType == "g1046" then
                require "hall.BedWarServer"
            else
                require "game.BedWarServer"
            end
            SLOG("ScriptMain: BedWarServer module loaded", 0)
        end)
        if not ok2 then
            SLOG("ScriptMain: require BedWarServer failed: " .. tostring(e2), 2)
        end
        local ok3, e3 = pcall(function()
            local keys = DbUtil:getAllKey()
            for _, key in pairs(keys) do
                DBManager:addMustLoadSubKey(key)
            end
            SLOG("ScriptMain: loaded " .. tostring(#keys) .. " db keys", 0)
        end)
        if not ok3 then
            SLOG("ScriptMain: DbUtil/DBManager step failed: " .. tostring(e3), 2)
        end
        local ok4, e4 = pcall(function()
            BedWarServer.onGameInit(config)
            SLOG("ScriptMain: BedWarServer.onGameInit done", 0)
        end)
        if not ok4 then
            SLOG("ScriptMain: onGameInit failed: " .. tostring(e4), 2)
        end
    end)
end)
if not ok then
    SLOG("ScriptMain: registerCallBack failed: " .. tostring(err), 2)
end

SLOG("ScriptMain: module loaded", 0)