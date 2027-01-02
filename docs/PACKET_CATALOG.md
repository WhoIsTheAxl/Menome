# Packet catalog (Blockman Go 1.24.4, engine 10068)

Source: `volkr-src/dev/logic/Src/Network/protocol/` (engine-10068 source tree).
Wire format: see `docs/PROTOCOL.md` section "Wire format and dispatch".

Grades: [V] for names and member lists (literal source); [I] for whether 1.24.4 retail matches these ids (engine fork may differ slightly).

Counts: C2S enum has 175 real entries (excluding ProtocolBegin/ProtocolEnd/None); 169 have member definitions. S2C has 348 real entries; 340 have member definitions.

## Client -> Server (C2S)

| id | name | payload (field order) |
|---|---|---|
| 2 | Login | String m_gameToken; String m_playerName; ui32 m_engineVersion; ui64 m_platformUserId; ui64 m_gameTimestamp; String m_language; String m_clientInfo; bool m_enableIndie; String m_dispatchRequestId; bool m_isReconnect; int m_gameTimeToday |
| 3 | Logout | (empty payload) |
| 4 | ClientReady | i32 m_status |
| 5 | Attack | i32 m_targetEntityRuntimeId; real32 m_targetX; real32 m_targetY; real32 m_targetZ |
| 6 | Animate | i32 m_entityRuntimeId; NETWORK_DEFINE::PacketAnimateType m_animateType; i32 m_value; i32 holdItemId; String holdItemActor |
| 7 | PlayerMovement | i32 m_playerRuntimeId; real32 m_x; real32 m_y; real32 m_z; real32 m_yaw; real32 m_pitch; bool m_onGround; bool m_moving; bool m_rotating |
| 8 | VehicleMovement | i32 m_vehicleId; real32 m_x; real32 m_y; real32 m_z; real32 m_yaw; real32 m_velocityX; real32 m_velocityY |
| 9 | Rebirth | String m_playerName; ui16 m_netVersion |
| 10 | PlayerAction | NETWORK_DEFINE::PacketPlayerActionType action |
| 11 | CraftWithCraftingTable | i32 recipeId; PACKET_DETAIL::Vector3i craftingTablePosition |
| 12 | CraftWithHand | i32 recipeId |
| 13 | SwapItemPosition | i32 index1; i32 index2 |
| 14 | DropItemPosition | i32 inventoryIndex |
| 15 | EquipArmor | i32 slotIndex |
| 16 | UnequipArmor | i32 slotIndex |
| 17 | ChangeItemInHand | i32 slotIndex; i32 currentItemIndex |
| 18 | ChangeCurrentItem | (no member definition in source) |
| 19 | UseItem | NETWORK_DEFINE::C2SPacketUseItemUseType useType; PACKET_DETAIL::Vector3i pos; i32 param0 |
| 20 | StartBreakBlock | i16 x; i16 y; i16 z |
| 21 | AbortBreakBlock | (empty payload) |
| 22 | FinishBreakBlock | (empty payload) |
| 23 | PlaceBlock | i16 blockPosX; i16 blockPosY; i16 blockPosZ; i32 face; PACKET_DETAIL::Vector3 hitPos |
| 24 | ChatMessageString | i32 m_chatType; std::shared_ptr<ChatComponentString> m_chatComponent |
| 25 | ChatMessageTranslation | (no member definition in source) |
| 26 | ActivateBlock | i16 blockPosX; i16 blockPosY; i16 blockPosZ; i32 face; PACKET_DETAIL::Vector3 hitPos |
| 27 | ExchangeItemStack | i32 touchTime; i32 index; i32 face; PACKET_DETAIL::Vector3 hitPos; i16 blockPosX; i16 blockPosY; i16 blockPosZ; i32 targetIndex; bool isPlayerInventoryToChest; bool isEnderChest |
| 28 | UseProp | String m_propId |
| 29 | Ping | ui32 m_clientSendPingTime; ui32 m_clientRecvLastPingAckTime |
| 30 | LaunchArrow | real32 cdTime; PACKET_DETAIL::Vector3 playerPos; real32 playerYaw; real32 playerPitch; ui32 arrowID |
| 31 | LaunchBullet | ui32 bulletID; PACKET_DETAIL::Vector3 playerPos; real32 playerYaw; real32 playerPitch |
| 32 | SpawnVehicle | ui32 carID; PACKET_DETAIL::Vector3 pos; real32 yaw |
| 33 | GunFireResult | PACKET_DETAIL::Vector3 pos; PACKET_DETAIL::Vector3 dir; ui32 tracyType; PACKET_DETAIL::Vector3i blockPos; PACKET_DETAIL::Vector3 hitpos; ui32 hitEntityID; bool isNeedConsumeBullet; bool isHeadshot |
| 34 | CloseContainer | i16 containerPosX; i16 containerPosY; i16 containerPosZ |
| 35 | UseThrowableItem | (empty payload) |
| 36 | SplashPotion | PACKET_DETAIL::Vector3 playerPos; real32 playerYaw; real32 playerPitch |
| 37 | SetFlying | bool8 isFlying |
| 38 | BuyCommodity | i32 merchantId; i32 groupIndex; i32 commodityIndex; i32 commodityId |
| 39 | TakeVehicle | bool8 onoff; i32 vehicleId |
| 40 | GunShootTarget | (no member definition in source) |
| 41 | ReloadBullet | (empty payload) |
| 42 | BuyGoods | i32 groupIndex; i32 goodsIndex; i32 goodsId |
| 44 | SelectRole | i32 role |
| 45 | BuyVehicle | i32 vehicleId |
| 46 | LockVehicle | bool8 onoff; i32 vehicleId |
| 47 | VehicleAction | i32 vehicleId; i32 state |
| 48 | BuyRespawn | bool8 isRespawn; i32 uniqueId; i32 index |
| 49 | GoNpcMerchant | float yaw; float x; float y; float z |
| 50 | ClickTeleport | (empty payload) |
| 51 | LeaveAircraft | (empty payload) |
| 52 | ChangeClothes | i32 actorId; String partName |
| 53 | RestClothes | (empty payload) |
| 54 | FriendOperation | i32 operationType; ui64 userId |
| 55 | SetParachute | bool8 isParachute |
| 56 | SkillType | int skillType; bool8 skillStatus |
| 57 | ChangePlayerActor | (empty payload) |
| 58 | ClickChangeActor | (empty payload) |
| 59 | CameraLockMovement | PACKET_DETAIL::Vector3 nextPosition |
| 60 | CameraLock | bool8 isLocked |
| 61 | PickUpItemPay | i32 itemId; i32 itemEntityId |
| 62 | AttackActorNpc | i32 entityId |
| 63 | GetManor | (empty payload) |
| 64 | SellManor | (empty payload) |
| 65 | UpgradeManor | (empty payload) |
| 66 | BuyHouse | BLOCKMAN::ManorHouse m_house |
| 67 | BuyFurniture | BLOCKMAN::ManorFurniture m_furniture |
| 68 | DeleteManorMessage | BLOCKMAN::ManorMessage m_message |
| 69 | BuildHouse | BLOCKMAN::ManorHouse m_house |
| 70 | PutFurniture | BLOCKMAN::ManorFurniture m_furniture; BLOCKMAN::PutFurnitureStatus m_status |
| 71 | RecycleFurniture | BLOCKMAN::ManorFurniture m_furniture |
| 72 | ManorTeleport | (empty payload) |
| 73 | CallOnManor | ui64 m_targetUserId; i32 m_from; bool8 m_isFriend; i64 m_score |
| 74 | GiveRose | ui64 m_targetUserId |
| 75 | RequestUpdateRealTimeRank | (empty payload) |
| 76 | BuySwitchableProp | String uniqueId |
| 77 | BuyUpgradeProp | String uniqueId |
| 78 | AttackCreatureEntity | i32 entityId |
| 79 | UpgradeResource | i32 resourceId |
| 80 | WatchRespawn | (empty payload) |
| 81 | MovementInput | float forward; float strafe |
| 82 | SendJumpChanged | bool isJump |
| 83 | SendPlayerRotation | float yaw; float pitch |
| 84 | SendDownChanged | bool isDown |
| 85 | NeedUpdateMerchantCommodities | i32 merchantId |
| 86 | SyncCustomTipResult | String extra; bool bResult |
| 87 | RelaseItemSkill | int skillItemId |
| 88 | BuildWarOpenShop | (empty payload) |
| 89 | BuildWarGrade | ui8 grade |
| 90 | BuildWarOpenGuessResult | (empty payload) |
| 91 | BuildWarGuessVisit | ui64 m_platformUserId |
| 92 | BuildWarGuessSuc | i32 guessRoomId |
| 93 | BuildWarShowResult | (empty payload) |
| 94 | GetCommodity | i32 merchantId; i32 groupIndex; i32 commodityIndex; i32 commodityId |
| 95 | UnlockCommodity | i32 merchantId; i32 groupIndex; i32 commodityIndex; i32 commodityId |
| 96 | BreakBlockInstantly | (no member definition in source) |
| 97 | PlayerInteractionActionMesage | ui64 m_targetUserId; String m_langKey; vector<String>::type args |
| 98 | AttackEntity | i32 entityId |
| 99 | BuyEnchantmentProp | String uniqueId |
| 100 | ConsumeTipResult | String extra; bool bResult |
| 101 | BuySuperProp | String uniqueId |
| 102 | BuyCustomProp | String uniqueId |
| 103 | ClickBackHall | (empty payload) |
| 104 | LongHitEntity | i32 entityId |
| 105 | UseFishingRod | (empty payload) |
| 106 | UseCannon | i32 entityId |
| 107 | UpdateUserMoney | (empty payload) |
| 108 | BuyBullet | (empty payload) |
| 109 | RanchBuyItem | i32 itemId; i32 num; i32 totalPrice; i32 currencyType |
| 110 | RanchBuyBuildItem | i32 itemId; i32 num; i32 type; i32 currencyType |
| 111 | RanchOperation | BLOCKMAN::RanchOperationType m_type |
| 112 | RanchReceive | ui64 referrer |
| 113 | RanchExpand | i32 landCode |
| 114 | RanchShortcut | i32 landCode; i32 moneyType |
| 115 | RanchDestroyHouse | (empty payload) |
| 116 | RanchSellItem | i32 itemId; i32 num |
| 117 | RanchBuyItems | vector<BLOCKMAN::RanchCommon>::type items |
| 118 | RanchBuildTakeProduct | i32 entityId; i32 itemId; i32 index |
| 119 | RanchBuildQueueOperation | i32 type; i32 entityId; i32 queueId; i32 productId |
| 120 | RanchBuildRemove | i32 actorId |
| 121 | RanchOrderOperate | i32 type; i32 orderId; i32 index |
| 122 | RanchExBegin | (empty payload) |
| 123 | RanchExTaskFinish | i32 itemId; i32 itemNum |
| 124 | RanchGiftsOrInvite | i32 type; i64 targetUserId |
| 125 | RanchHelpFinish | i64 type; i64 helpId |
| 126 | ReceiveMailReward | i64 mailId |
| 127 | ReceiveRanchAchievementReward | i64 achievementId |
| 128 | RanchGoExplore | (empty payload) |
| 129 | ChangeCurrentItemInfo | i32 itemIndex |
| 130 | SpeedUpCrop | Vector3i blockPos; i32 blockId |
| 131 | UseCubeFinshOrder | i32 orderId; i32 index |
| 132 | BuyFlyingPermissionResult | bool isSuccessful |
| 133 | ResetCloseup | PACKET_DETAIL::Vector3 playerPos |
| 134 | KeepItem | bool isKeepItem; int reviveType |
| 135 | OpenEnchantMent | (empty payload) |
| 136 | EnchantmentEffectClick | i32 equipId; i32 consumeId; i32 index |
| 137 | EnchantmentQuick | i32 equipId; i32 effectIndex |
| 138 | SelectLottery | String uniqueId |
| 139 | LotteryAgain | (empty payload) |
| 140 | HallLotteryAgain | int luck_times; int entityId |
| 141 | SetSpYaw | bool8 isSpYaw; float radian |
| 142 | EffectGunFire | PACKET_DETAIL::Vector3 endPos; PACKET_DETAIL::Vector3i blockTargetPos; bool isNeedConsumeBullet; bool hasBlockTarget |
| 143 | EffectGunFireResult | ui32 hitEntityId; ui32 gunId; PACKET_DETAIL::Vector3i blockPos; PACKET_DETAIL::Vector3 hitPos; PACKET_DETAIL::Vector3 dir; ui32 traceType; bool isHeadshot |
| 144 | EffectGunFireExplosionResult | PACKET_DETAIL::Vector3 hitPos; ui32 gunId |
| 145 | StopLaserGun | (empty payload) |
| 146 | ConsumeBullet | (empty payload) |
| 147 | BirdBagOperation | i64 birdId; i32 operationType |
| 148 | BirdStoreOperation | i32 storeId; i32 goodsId; i32 operationType |
| 149 | BirdPersonalStoreBuyGoods | i32 tabId; i32 goodsId |
| 150 | BirdFuse | vector<i64>::type birdIds |
| 151 | BirdOpenTreasureChest | i32 entityId |
| 152 | BirdLottery | i32 entityId |
| 153 | BirdTask | i32 entityId; i32 taskId |
| 154 | BirdFeed | i64 birdId; i32 foodId; i32 num |
| 155 | BirdSetDress | i64 birdId; i32 dressType; i32 dressId |
| 156 | GlideOperation | bool isOpenGlide |
| 157 | BirdOpenEggChest | i32 entityId |
| 158 | BirdCheckin | i32 type |
| 160 | BuyQuicklyBuildBlock | (empty payload) |
| 161 | PlayingSelectableAction | int m_actionId; String m_langKey |
| 162 | UpdateUserSelectableAction | (empty payload) |
| 163 | SendGuideInfo | i32 guideId; i32 guideStatus |
| 164 | WatchAdFinished | int type; String params; int code |
| 165 | PlaceSchematic | i16 schematicId; String fileName; i16 blockPosX; i16 blockPosY; i16 blockPosZ; bool xImage; bool zImage |
| 166 | FormulationSubmit | i32 Id; i32 count |
| 167 | RemoveItemPosition | i32 inventoryIndex |
| 168 | RechgargeResult | i32 type; i32 result |
| 169 | ClientCommonData | String name; String key; String data |
| 170 | SkyBlockProductNpc | (no member definition in source) |
| 171 | SyncVehicleInput | i32 entityId; real32 turningRadius; real32 throttle; bool8 braking |
| 172 | VehicleHornSoundSource | PACKET_DETAIL::Vector3 pos |
| 173 | SkyBlockOpenGame | (no member definition in source) |
| 174 | BindEntity | int parentEntityId; int childEntityId; String nodeName; int idleActionId |
| 175 | UnbindEntity | int childEntityId |
| 176 | FlyingMountMovement | i32 entityId; PACKET_DETAIL::Vector3 position; real32 bodyOrientW; real32 bodyOrientX; real32 bodyOrientY; real32 bodyOrientZ; real32 viewOrientW; real32 viewOrientX; real32 viewOrientY; real32 viewOrientZ |
| 177 | FloatingMountMovement | i32 entityId; PACKET_DETAIL::Vector3 position; real32 bodyYaw; real32 viewYaw; real32 pitch |
| 178 | PlayerSprintChanged | i32 playerEntityId; bool isSprintInput |

## Server -> Client (S2C)

| id | name | payload (field order) |
|---|---|---|
| 1 | ServerCommonData | String name; String key; String data |
| 2 | SyncPlayerMovementInput | i32 playerEntityId; float forward; float strafe |
| 3 | SyncPlayerRotation | i32 playerEntityId; FixedLengthInteger<uint8_t> rotationYaw; FixedLengthInteger<uint8_t> rotationPitch |
| 4 | EntityPlayerTeleport | i32 m_entityId; i32 m_x; i32 m_y; i32 m_z |
| 5 | UpdateBlockChunks | vector<NETWORK_DEFINE::TempChunk>::type updates |
| 6 | SyncVehicleMovement | i32 entityId; real32 velocityX; real32 velocityY; real32 yaw; real32 posX; real32 posY; real32 posZ |
| 7 | SyncVehicleInput | i32 entityId; real32 turningRadius; real32 throttle; bool8 braking |
| 8 | SyncVehicleHornSound | PACKET_DETAIL::Vector3 pos |
| 9 | SpawnFlyingMount | i32 entityId; i32 riderId; i32 mountSettingId; PACKET_DETAIL::Vector3 position; real32 bodyOrientW; real32 bodyOrientX; real32 bodyOrientY; real32 bodyOrientZ; real32 viewOrientW; real32 viewOrientX; real32 viewOrientY; real32 viewOrientZ |
| 10 | FlyingMountMovement | i32 entityId; PACKET_DETAIL::Vector3 position; real32 bodyOrientW; real32 bodyOrientX; real32 bodyOrientY; real32 bodyOrientZ; real32 viewOrientW; real32 viewOrientX; real32 viewOrientY; real32 viewOrientZ |
| 11 | MountFlyingMount | i32 entityId; i32 mountId |
| 12 | SpawnFloatingMount | i32 entityId; i32 riderId; i32 mountSettingId; PACKET_DETAIL::Vector3 position; real32 bodyYaw; real32 viewYaw; real32 pitch |
| 13 | FloatingMountMovement | i32 entityId; PACKET_DETAIL::Vector3 position; real32 bodyYaw; real32 viewYaw; real32 pitch |
| 14 | MountFloatingMount | i32 entityId; i32 mountId |
| 15 | GameInfo | i32 m_playerRuntimeId; PACKET_DETAIL::Vector3i spawnPos; vector<String>::type recipes; bool8 isTimeStopped; i32 sex; i32 vip; String m_gameType; i32 m_defaultIdle; vector<i32>::type m_selectableActions; vector<NETWORK_DEFINE::CoinMapping>::type m_coinMapping |
| 16 | Disconnect | (no member definition in source) |
| 17 | AddPlayer | (no member definition in source) |
| 18 | UpdateBlocks | vector<NETWORK_DEFINE::S2CPacketUpdateBlockInfo>::type updates |
| 19 | PlayerList | (no member definition in source) |
| 20 | MovePlayer | (no member definition in source) |
| 21 | EntityMovement | i32 m_entityId; i16 m_x; i16 m_y; i16 m_z; real32 m_yaw; real32 m_pitch; bool m_moving; bool m_rotating |
| 22 | EntityTeleport | i32 m_entityId; i32 m_x; i32 m_y; i32 m_z; real32 m_yaw; real32 m_pitch |
| 23 | EntityVelocity | i32 m_entityID; i32 m_motionX; i32 m_motionY; i32 m_motionZ |
| 24 | EntityHeadRotation | i32 m_entityID; real32 m_headYaw |
| 25 | SpawnVehicle | i32 m_entityID; String m_custom_properties; i32 m_itemID; i32 m_itemDamage; PACKET_DETAIL::Vector3 m_pos; PACKET_DETAIL::Vector3 m_motion; real32 m_pitch; real32 m_yaw; i32 m_type; i32 m_throwerID; i32 potionId; i32 amplifier; i32 duration; String weight; real32 m_scale; real32 m_textScale; real32 height; bool m_onFire; bool isAmbient; bool isSplashPotion; bool isPotionDurationMax |
| 26 | SpawnPlayer | i32 m_entityID; String m_name; String m_showName; i32 m_posX; i32 m_posY; i32 m_posZ; real32 m_yaw; real32 m_pitch; i32 m_sex; i32 m_vip; i32 m_teamId; String m_teamName; ui64 m_platformUserId; i32 m_defaultIdle; real32 m_SpYawRadian; String m_holdItemActor; bool m_invisible; bool m_isSpYaw; bool m_isNamePerspective; bool m_isConcealPower |
| 27 | SpawnExpOrb | i32 m_entityID; i32 m_posX; i32 m_posY; i32 m_posZ; i32 m_xpValue |
| 28 | SpawnMob | i32 m_entityID; i32 m_type; i32 m_posX; i32 m_posY; i32 m_posZ; i32 m_motionX; i32 m_motionY; i32 m_motionZ; i16 m_yaw; i16 m_pitch; i16 m_headYaw |
| 29 | RemoveEntity | i32 m_entityID |
| 30 | Animate | i32 m_entityRuntimeId; NETWORK_DEFINE::PacketAnimateType m_animateType; i32 m_value; i32 m_holdItemId |
| 31 | UpdatePlayerAttribute | i32 m_entityRuntimeId; real32 m_health; i32 m_air; i32 m_foodLevel; i32 m_maxfoodLevel; i32 m_waterLevel; i32 m_maxwaterLevel; real32 m_foodSaturationLevel |
| 32 | Rebirth | i32 m_playerRuntimeId; i16 m_posX; i16 m_posY; i16 m_posZ; i32 m_sex; i32 m_vip; String m_showName; i32 m_defaultIdle |
| 33 | PlayerAction | i32 playerId; NETWORK_DEFINE::PacketPlayerActionType action |
| 34 | CraftItem | (no member definition in source) |
| 35 | EquipArmors | i32 playerId; vector<ArmorInfo>::type armors |
| 36 | UnequipArmor | i32 playerId; i32 slotIndex |
| 37 | DestroyArmor | i32 playerId; i32 slotIndex |
| 38 | ChangeItemInHand | i32 playerId; i32 itemId; i32 meta; bool8 enchanted |
| 39 | ChangeCurrentItem | i32 itemIndex |
| 40 | PlayerInventory | i32 extra_inventory_count; vector<NETWORK_DEFINE::ItemStackInfo>::type playerInventory |
| 41 | ChatMessageString | i32 m_chatType; std::shared_ptr<ChatComponentString> m_chatComponent |
| 42 | ChatMessageTranslation | i32 m_chatType; std::shared_ptr<ChatComponentTranslation> m_chatComponent |
| 43 | PlayerInvisible | bool isInvisible; i32 entityId |
| 44 | AddEntityEffect | i32 entityId; i32 potionId; i32 amplifier; i32 duration; bool isAmbient; bool isSplashPotion; bool isPotionDurationMax |
| 45 | RemoveEntityEffect | i32 entityId; i32 potionId |
| 46 | ChestInventory | i32 entityId; i16 blockPosX; i16 blockPosY; i16 blockPosZ; i32 face; PACKET_DETAIL::Vector3 hitPos; vector<NETWORK_DEFINE::ItemStackInfo>::type chestInventory |
| 47 | UsePropResults | String m_propId; i32 m_results |
| 48 | UserIn | ui64 m_platformUserId; String m_nickName; i32 m_teamId; String m_teamName; i32 m_curPlayer; i32 m_maxPlayer; i32 m_vip; i32 m_sex; String m_picUrl; String m_country; String m_lang |
| 49 | UserOut | ui64 m_platformUserId |
| 50 | LoginFailure | i32 m_resultCode |
| 51 | Ping | ui32 m_clientSendPingTime |
| 52 | SyncWorldTime | i64 time |
| 53 | ChatMessageNotification | i32 m_chatType; std::shared_ptr<ChatComponentNotification> m_chatComponent |
| 54 | Settlement | String m_gameType; String m_gameResult |
| 55 | Gameover | String m_overMessage; i32 m_code |
| 56 | CloseContainer | bool8 m_close; i32 m_playerID; i16 m_containerPosX; i16 m_containerPosY; i16 m_containerPosZ |
| 57 | PlaySound | uint m_soundType; i32 m_entityId; uint m_channelId |
| 58 | Explosion | real32 m_size; vector<PACKET_DETAIL::Vector3i>::type m_poss; PACKET_DETAIL::Vector3 m_pos; PACKET_DETAIL::Vector3 m_motion; real32 m_customsize; bool8 m_smoke |
| 59 | SetSignTexts | vector<SignData>::type signData |
| 60 | SetAllowFlying | bool8 allowFlying |
| 61 | ChangePlayerInfo | i32 m_playerId; String m_playerShowName |
| 62 | GameStatus | i32 m_status |
| 63 | SetWatchMode | i32 playerId; bool8 isWatchMode |
| 64 | UpdateMerchant | i32 id; String nameLang; String name; vector<BLOCKMAN::CommodityGroup>::type commodities |
| 65 | SetFlying | i32 playerId; bool8 isFlying |
| 66 | PlayerSettlement | String m_result; bool8 m_isNextServer |
| 67 | GameSettlement | String m_result; bool8 m_isNextServer |
| 68 | UserAttr | i32 entityId; i32 faceId; i32 hairId; i32 topsId; i32 pantsId; i32 shoesId; i32 glassesId; i32 scarfId; i32 wingId; i32 hatId; i32 decoratehatId; i32 armId; i32 tailId; i32 extrawingId; i32 footHaloId; i32 backEffectId; i32 crownId; i32 bagId; i32 headEffectId; SkinColor skinColor; i32 defaultIdle; vector<i32>::type selectableActions; vector<i32>::type suitsId; real32 scale; i32 holdItemId; String holdItemActor; String commonData; i32 privilegeId |
| 69 | DebugString | String debugString |
| 70 | PlayerLifeStatus | ui64 m_platformUserId; bool8 m_isLife |
| 71 | SyncWorldWeather | String weather; i32 time |
| 72 | BedDestroy | i32 m_teamId |
| 73 | CheckCSVersionResult | bool8 m_success; int m_serverVersion |
| 74 | RespawnCountdown | i32 m_second |
| 75 | AllPlayerTeamInfo | String m_result |
| 76 | ChangePlayerTeam | ui64 m_platformUserId; i32 m_teamId |
| 77 | PlayerChangeActor | int m_entityId; String m_actorName; String m_bodyId |
| 78 | PlayerRestoreActor | int m_entityId |
| 79 | ReloadBullet | (empty payload) |
| 80 | UpdateShop | vector<BLOCKMAN::GoodsGroup>::type m_goods; vector<BLOCKMAN::RespawnGoods>::type m_respawnGoods |
| 81 | UpdateShopGoods | i32 groupIndex; i32 goodsIndex; i32 limit |
| 82 | ShoppingResult | i32 code; String result |
| 83 | InitMoney | i64 diamondBlues; i64 diamondGolds; i64 golds |
| 84 | SyncGunFireResult | ui32 sourceEntityId; ui32 gunId; PACKET_DETAIL::Vector3 pos; PACKET_DETAIL::Vector3 dir; ui32 tracyType; PACKET_DETAIL::Vector3i blockPos; PACKET_DETAIL::Vector3 hitpos; ui32 hitEntityID; bool isHeadshot |
| 85 | SyncTakeVehicle | ui32 playerId; ui32 vehicleId; bool onoff; bool isDriver |
| 86 | ChangeMaxHealth | i32 entityId; float health; bool singleMaxHealth |
| 87 | UpdateCurrency | i64 currency |
| 88 | SelectRoleData | String result |
| 89 | SyncPlayerOwnVehicle | vector<int>::type m_vehicles |
| 90 | SyncLockVehicle | ui32 playerId; bool8 onoff; ui32 vehicleId |
| 91 | SyncVehicleState | i32 entityId; i32 driverId; i32 state; real32 velocityX; real32 velocityY; real32 turningRadius; real32 throttle; vector<i32>::type m_passengers; bool isLocked; bool hasDriver; bool braking |
| 92 | SyncVehicleAction | i32 entityId; i32 state |
| 93 | NotifyGetMoney | i32 count |
| 94 | NotifyGetItem | i32 itemId; i32 meta; i32 count |
| 95 | BuyCommodityResult | i32 code; String result |
| 96 | ShowBuyRespawn | i32 times |
| 98 | ShowGoNpcMerchant | i32 entityId; float x; float y; float z; float yaw |
| 99 | UpdateBackpack | i32 capacity; i32 maxCapacity |
| 100 | RankData | i32 entityId; String result |
| 101 | ActivateTrigger | i16 blockPosX; i16 blockPosY; i16 blockPosZ; i32 blockId; i32 triggerType; ui32 triggerIndex |
| 102 | UpdateRankNpc | i32 id; String nameLang; String name; String rankInfo |
| 103 | TakeAircraft | i32 entityId; i32 passengerId; bool8 isOn |
| 104 | AircraftStartFly | i32 entityId; float speed; PACKET_DETAIL::Vector3 startPos; PACKET_DETAIL::Vector3 endPos |
| 105 | SyncAircraftState | i32 entityId; i32 flyingTick; bool8 isFlying; float speed; PACKET_DETAIL::Vector3 startPos; PACKET_DETAIL::Vector3 endPos; vector<i32>::type m_passengers |
| 106 | FriendOperation | i32 operationType; ui64 userId |
| 107 | ChangeAircraftUI | bool8 isShowUI |
| 108 | AirDorp | PACKET_DETAIL::Vector3 m_airDropPos |
| 109 | PoisonCircleRange | PACKET_DETAIL::Vector3 minSafeRange; PACKET_DETAIL::Vector3 maxSafeRange; PACKET_DETAIL::Vector3 minPoisonRange; PACKET_DETAIL::Vector3 maxPoisonRange; float speed |
| 110 | MemberLeftAndKill | i32 m_left; i32 m_kill |
| 111 | SyncBlockDestroyeFailure | Bool destroyeStatus; i32 destroyeFailureType |
| 112 | SkillType | i32 skillType; float duration; float coldDownTime |
| 113 | SyncChangePlayerActorInfo | int changeActorCount; int needMoneyCount; String actorName |
| 114 | SyncNpcActorInfo | i32 entityId; String actorName; String headName; String skillName; String haloEffectName; String content; bool isCanObstruct; bool isCanCollided; bool isSuspended; float scale; float height |
| 115 | SyncHideAndSeekBtnStatus | bool isShowChangeActorBtn; bool isShowChangeCameraBtn; bool isShowOtherBtn |
| 116 | EntitySkillEffect | String name; float duration; i32 width; i32 height; int density; PACKET_DETAIL::Vector3 position; PACKET_DETAIL::Vector3 color |
| 117 | PickUpItemOrder | i32 itemId; i32 pickUpPrice; i32 moneyType; i32 itemEntityId |
| 118 | RequestResult | i32 itemId; i32 resultCode; String resultMessage |
| 119 | SyncGameTimeShowUi | int time; bool isShowUI |
| 121 | SyncCameraLock | i32 entityId; bool isCameraLock |
| 122 | DeathUnequipArmor | i32 entityId |
| 123 | SyncChangeEntityPerspece | int View |
| 124 | ChangeHeart | i32 hp; i32 maxHp |
| 125 | UpdateRealTimeRankInfo | String result |
| 126 | UpdateGameMonsterInfo | i32 currCheckPointNum; i32 surplusMonsterNum; i32 surplusCheckPointNum |
| 127 | UpdateBossBloodStrip | i32 currBloodStrip; i32 maxBloodStrip |
| 128 | SwitchablePropsData | String data |
| 129 | UpgradePropsData | String data |
| 130 | PersonalShopTip | String tip |
| 131 | CreateHouseFromSchematic | String fileName; PACKET_DETAIL::Vector3i start_pos; ui64 rakssid; int blockId; int offset; LORD::vector<PACKET_DETAIL::Vector3i>::type placeCoverResultVector3i; LORD::vector<bool>::type placeCoverResultBool; bool xImage; bool zImage; bool createOrDestroy; bool coverBlock |
| 132 | SyncEntityCreature | i32 entityId; String actorName; String nameLang; int creatureEntityType; bool canFly; bool keepJumping; bool onGround |
| 133 | SyncCreatureEntityAction | i32 entityId; int actionStatus; int baseAction; int preBaseAction |
| 134 | EntitySpeedLevel | i32 entityId; i32 speedLevel |
| 135 | PlayerExpInfo | i32 level; float exp; i32 maxExp |
| 136 | FillAreaByBlockIdAndMate | PACKET_DETAIL::Vector3i start_pos; PACKET_DETAIL::Vector3i end_pos; i32 block_id; i32 mate |
| 137 | ShowPlayerOperation | ui64 m_targetUserId; String m_targetUserName |
| 138 | ManorBtnVisible | bool visible |
| 139 | CallOnManorResetClient | ui64 m_targetUserId |
| 140 | UpdateManorOwner | vector<BLOCKMAN::ManorOwner>::type m_owners |
| 141 | SpawnCreatureBullet | int entityId; int type; int throwerId; int targetId; String bombEffect; float speedFactor; float yawY |
| 142 | ShowUpgradeResourceUI | i32 itemId; i32 itemNum; i32 resourceId; String tipString |
| 143 | UpdateBasementLife | float curLife; float maxLife |
| 144 | CustomTipMsg | String messageLang; String extra |
| 145 | EntityPlayerOccupation | int entityId; int occupation |
| 146 | SpwanSkillItemThrowable | int throwerId; int skillId; bool notCustomSpeed; bool isActor; PACKET_DETAIL::Vector3 pos; PACKET_DETAIL::Vector3 motion |
| 147 | SyncSessionNpc | i32 entityId; i32 sessionType; i32 timeLeft; String name; String nameLang; String actorBody; String actorName; String actorAction; String actorBodyId; String sessionContent; String effectName; bool isPerson; bool isCanCollided; bool isSuspended |
| 148 | UpdateManor | BLOCKMAN::ManorInfo m_manorInfo; BLOCKMAN::ManorInfo m_nextManorInfo; vector<BLOCKMAN::ManorHouse>::type m_manorHouses; vector<BLOCKMAN::ManorFurniture>::type m_manorFurnitures; vector<BLOCKMAN::ManorMessage>::type m_manorMessages |
| 149 | SyncPlayerJumpChanged | i32 playerEntityId; bool isJump |
| 150 | SyncPlayerDownChanged | i32 playerEntityId; bool isDown |
| 151 | SyncPlayerSetFlyingState | i32 playerEntityId; bool isFlying |
| 152 | GameTipNotification | i32 m_tipType; std::shared_ptr<ChatComponentNotification> m_chatComponent |
| 153 | UpdateChestInventory | i16 blockPosX; i16 blockPosY; i16 blockPosZ; vector<NETWORK_DEFINE::ItemStackInfo>::type chestInventory |
| 154 | UpdateMerchantInfo | i32 id; String nameLang; String name |
| 155 | UpdateMerchantCommodities | i32 id; vector<BLOCKMAN::CommodityGroup>::type commodities |
| 157 | ShowBuildWarBlockBtn | bool isNeedOpen |
| 158 | ShowBuildWarPlayNum | ui8 cur_num; ui8 max_num |
| 159 | ShowBuildWarLeftNum | bool show; ui16 left_time; String theme |
| 160 | OpenShopByEntityId | int entityId |
| 161 | ShowBuildWarGrade | bool openOrClose; bool show; String msg; ui8 left_time |
| 162 | ShowBuildWarGuessResult | bool right; int rank |
| 163 | ShowBuildWarGuessUi | String info; int guess_room_id |
| 164 | GameSettlementExtra | bool guess_right; String guess_name; int guess_reward |
| 165 | UnlockedCommodity | i32 merchantId; i32 itemId; i32 meta |
| 166 | InitUnlockedCommodity | i32 itemId; i32 meta |
| 167 | CloseBGM | (empty payload) |
| 168 | SetArmItem | int itemId |
| 169 | TeamResourcesUpdate | String m_data |
| 170 | ActorNpcContent | int entityId; String content |
| 171 | BuildProgress | String name; int curProgress; int maxProgress; String iconPath |
| 172 | EnchantmentPropsData | String data |
| 173 | PersonalSuperPropsData | String data |
| 174 | EnableMovement | int entityId |
| 175 | ConsumeCoinTip | String message; int coinId; int price; String extra |
| 176 | SuperPropsData | String data |
| 177 | SuperShopTip | String tip |
| 178 | ChangeDefense | i32 defense; i32 maxDefense |
| 179 | ChangeAttack | i32 attack; i32 maxAttack |
| 180 | AddSimpleEffect | String effectName; PACKET_DETAIL::Vector3 position; float yaw; int duration; float scale |
| 181 | EnterOtherGame | String gameType; ui64 targetId; String mapId |
| 182 | KillMsg | String data |
| 183 | ShowPersonalShop | (empty payload) |
| 184 | PersonalShopArea | PACKET_DETAIL::Vector3 startPos; PACKET_DETAIL::Vector3 endPos |
| 185 | AddGunBulletNum | int gunId; int bulletNum |
| 186 | SubGunRecoil | int gunId; float recoil |
| 187 | CustomPropsData | String data |
| 188 | UpdateCustomProps | String data |
| 189 | SyncEntityBlockman | i32 entityId; i32 blockmanType; String nameLang; String actorBody; String actorName; String actorBodyId; float maxSpeed; float curSpeed; float addSpeed; bool isRecordRoute; int longHitTimes |
| 190 | BlockmanMoveAttr | i32 entityId; float pushX; float pushZ; float yaw; PACKET_DETAIL::Vector3 position; PACKET_DETAIL::Vector3 motion |
| 191 | CarDirection | i32 type; i32 direction |
| 192 | CarProgress | i32 type; float progress |
| 193 | EntityFrozenTime | i32 entityId; float time |
| 194 | EntityPlayerTeleportWithMotion | i32 m_entityId; real32 m_x; real32 m_y; real32 m_z; real32 m_mx; real32 m_my; real32 m_mz; bool m_isOnGround |
| 195 | SyncCannonActorInfo | i32 entityId; bool isCanObstruct; String actorName; String headName; String skillName; String haloEffectName; String content; String bodyId; String body |
| 196 | SpawnCannon | i32 m_entityID; PACKET_DETAIL::Vector3 m_pos; PACKET_DETAIL::Vector3 m_fallOnPos; real32 m_pitch; real32 m_yaw |
| 197 | SyncCannonFire | i32 cannonEntityId |
| 198 | SubGunFireCd | int gunId; float fireCd |
| 199 | CropInfo | Vector3i blockPos; i32 blockId; i32 stage; i32 curStageTime; i32 residueHarvestNum |
| 200 | SyncRanchInfo | BLOCKMAN::RanchInfo m_info |
| 201 | SyncRanchHouse | BLOCKMAN::RanchHouse m_house |
| 202 | SyncRanchStorage | BLOCKMAN::RanchStorage m_storage |
| 203 | SyncRanchRank | i32 m_rankType; vector<BLOCKMAN::RanchRank>::type m_ranks |
| 204 | SyncRanchBuild | i32 m_buildType; vector<BLOCKMAN::RanchBuild>::type m_builds |
| 205 | SyncEntityBuildNpc | i32 entityId; i32 m_actorId; ui64 m_userId; i32 m_productCapacity; i32 m_maxQueueNum; i32 m_queueUnlockPrice; i32 m_queueUnlockCurrencyType; vector<BLOCKMAN::ProductRecipe>::type m_recipes; vector<BLOCKMAN::RanchCommon>::type m_products; vector<BLOCKMAN::ProductQueue>::type m_unlockQueues |
| 206 | SyncEntityLandNpc | i32 entityId; ui64 userId; String name; String nameLang; String actorBody; String actorName; String actorBodyId; i32 status; i32 timeLeft; i32 landCode; i32 price; i32 totalTime; vector<BLOCKMAN::RanchCommon>::type recipe; vector<BLOCKMAN::RanchCommon>::type reward |
| 207 | RanchGain | vector<BLOCKMAN::RanchCommon>::type items |
| 208 | SyncRanchOrder | vector<BLOCKMAN::RanchOrder>::type m_orders |
| 209 | SyncRanchAchievement | vector<BLOCKMAN::RanchAchievement>::type m_achievements |
| 210 | SyncPlayerSpecialJump | i32 playerEntityId; float yFactor; float xFactor; float zFactor |
| 211 | ShowRanchExTip | ui16 type; ui16 num |
| 212 | ShowRanchExTask | bool show; String task |
| 213 | BroadcastMessage | i32 type; String content |
| 215 | RanchUnlockItem | vector<i32>::type items |
| 216 | ShowRanchExCurrentItemInfo | bool show; String itemInfo; i32 type; i32 num |
| 217 | ShowRanchExItem | bool show; String item |
| 218 | RanchTimePrice | vector<BLOCKMAN::RanchTimePrice>::type m_timePrices |
| 219 | RanchShortcutFreeTimes | vector<vector<i32>::type>::type m_shortcutFreeTimes |
| 220 | AppExpResult | i32 curLv; i32 toLv; i32 addExp; i32 curExp; i32 toExp; i32 upExp; i32 status |
| 221 | OccupationUnlock | String occupationInfo |
| 222 | BuyFlying | (empty payload) |
| 223 | PlayCloseup | PACKET_DETAIL::Vector3 playerPos; PACKET_DETAIL::Vector3 closeupPos; float farDistance; float nearDistance; float velocity; float duration; float yaw; float pitch |
| 224 | ShowBuyKeepItemTip | int coinType; int coin; int tipTime |
| 225 | SendOpenEnchantment | String data |
| 226 | EntityHurtTime | i32 entityId; float time |
| 227 | LotteryData | String data |
| 228 | LotteryResult | String firstId; String secondId; String thirdId |
| 229 | HideAndSeekHallResult | String itemInfo |
| 230 | EntityColorfulTime | i32 entityId; float time |
| 231 | EntitySelected | i32 entityId; int type |
| 232 | SyncPlayerSetSpYaw | i32 playerEntityId; bool isSpYaw; float radian |
| 233 | EntityDisableMoveTime | i32 entityId; float time |
| 234 | SyncEffectGunFire | ui32 shootingEntityId; ui32 gunId; PACKET_DETAIL::Vector3 endPos; bool hasBlockTarget; PACKET_DETAIL::Vector3i blockTargetPos |
| 235 | SyncEffectGunFireAtEntityResult | ui32 shootingEntityId; ui32 hitEntityId; PACKET_DETAIL::Vector3 hitPos; PACKET_DETAIL::Vector3 dir; ui32 traceType; bool isHeadshot; int gunId |
| 236 | SyncEffectGunFireAtBlockResult | PACKET_DETAIL::Vector3i blockPos; PACKET_DETAIL::Vector3 hitPos; PACKET_DETAIL::Vector3 dir; bool isRed; int gunId |
| 237 | SyncEffectGunFireExplosionResult | PACKET_DETAIL::Vector3 hitPos; ui32 gunId |
| 238 | StopLaserGun | i32 shootingEntityId |
| 239 | LogicSettingInfo | i32 m_mainInventorySize; i32 m_enderInventorySize; vector<BLOCKMAN::GunPluginSetting>::type m_gunSetting; vector<BLOCKMAN::BulletClipPluginSetting>::type m_bulletClipSetting; vector<BLOCKMAN::BlockDynamicAttr>::type m_blockDynamicAttr; vector<BLOCKMAN::ToolItemDynamicAttr>::type m_toolItemDynamicAttr; float m_thirdPersonDistance; int m_quicklyBuildBlockCost; int m_quicklyBuildBlockNum; float m_renderYawThreshold; float m_renderYawScale; String m_deathAnimEffect; int m_max_changes_in_on_chunk; vector<BLOCKMAN::SkillItem>::type m_skillItemSetting; float m_parachuteDownSpeed; float m_parachuteMoveSpeed; int m_gameWeatherType; bool m_sneakShowName; bool m_breakBlockSoon; bool m_isCanDamageItem; bool m_disableSelectEntity; bool m_canEatSetting; bool m_gunIsNeedBullet; bool m_hideClouds; bool m_canCloseChest; bool m_showGunEffectWithSingle; bool m_allowHeadshot; bool m_swordCanBreakBlock; bool m_need_durable; bool m_isUseMovingEnderChest; bool m_hideArmor; bool m_isSeparateCameraControl; bool m_useLocalScaleInHand |
| 240 | EnableAutoShoot | bool enable |
| 241 | Disarmament | bool isDisarmament |
| 242 | SetPlayerOpacity | i32 entityId; float opacityValue |
| 243 | NotifyGetGoods | String icon; i32 count |
| 244 | PlayerNamePerspective | i32 entityId; bool isPerspective |
| 245 | AddEntityFeature | i32 entityId; String name; String description; float duration; float scale; int type |
| 246 | SyncEntityFeature | i32 entityId; vector<BLOCKMAN::EntityFeature>::type entityFeatures |
| 247 | SyncEntityBulletin | i32 entityId; i32 bulletinId; String name; BLOCKMAN::BulletinRank userRank; vector<BLOCKMAN::BulletinRank>::type ranks |
| 248 | SyncEntityBird | i32 entityId; ui64 userId; i64 birdId; String nameLang; String actorName; String actorBody; String actorBodyId; String dressGlasses; String dressHat; String dressBeak; String dressWing; String dressTail; String dressEffect |
| 249 | SyncPlayerBagInfo | i32 entityId; bool isConvert; i32 curCapacity; i32 maxCapacity |
| 250 | SyncBirdStore | vector<BLOCKMAN::BirdStore>::type stores |
| 251 | SyncBirdPersonalStore | vector<BLOCKMAN::BirdPersonalStoreTab>::type personalStore |
| 252 | SyncBirdBag | BLOCKMAN::BirdBag birdBag |
| 253 | SyncBirdPlayerInfo | BLOCKMAN::BirdPlayerInfo playerInfo |
| 254 | SyncBirdDress | vector<BLOCKMAN::BirdDress>::type dress |
| 255 | SyncBirdFood | vector<BLOCKMAN::BirdFood>::type foods |
| 256 | SyncBirdTask | vector<BLOCKMAN::BirdTask>::type tasks |
| 257 | SyncBirdAtlas | vector<BLOCKMAN::BirdAtlas>::type atlas |
| 258 | BirdGain | vector<BLOCKMAN::BirdGain>::type items |
| 259 | BirdNestOperation | i64 birdId; bool isUnlock |
| 260 | SyncBirdScope | vector<BLOCKMAN::BirdScope>::type scopes |
| 261 | SyncBirdActivity | BLOCKMAN::BirdGiftBag activity |
| 262 | BirdLotteryResult | String eggBodyId; BLOCKMAN::BirdInfo birdInfo |
| 263 | SyncEntityAction | i32 entityId; int entityClass; int actionStatus; int baseAction; int preBaseAction |
| 264 | SyncBirdTimePrice | vector<BLOCKMAN::BirdTimePrice>::type timePrices |
| 265 | BirdAddScore | i32 score; i32 scoreType |
| 266 | SyncBirdBuff | vector<BLOCKMAN::BirdBuff>::type buffs |
| 267 | SyncEntityHealth | i32 entityId; float health; float maxHealth |
| 268 | SyncBirdSimulatorStoreItem | BLOCKMAN::BirdStore store |
| 269 | SyncBirdSimulatorTaskItem | bool isRemove; BLOCKMAN::BirdTask taskItem |
| 270 | SyncBirdSimulatorPersonStoreTab | BLOCKMAN::BirdPersonalStoreTab storeTab |
| 271 | BirdAddMessage | String message |
| 272 | ChangeGuideArrowStatus | PACKET_DETAIL::Vector3 arrowPos; bool flag |
| 273 | AddWallText | i32 type; i32 timeLeft; String text; PACKET_DETAIL::Vector3 textPos; float scale; float yaw; float pitch; float r; float g; float b; float a |
| 274 | DeleteWallText | PACKET_DETAIL::Vector3 textPos |
| 275 | SetPlayerGlide | i32 entityId; bool isGlide; bool isEquipWing; float glideMoveAddition; float glideDropResistance |
| 276 | ShowAddCarryGuide | (empty payload) |
| 277 | BirdCheckinData | String data |
| 278 | ShowBirdFeedGuide | (empty payload) |
| 279 | BirdShowWingTip | i32 page |
| 280 | DefaultNotification | String content |
| 281 | NotifyKills | String icon; uint soundType; i32 stay; i32 animate |
| 282 | SupplyTip | String icon; i32 value; i32 type |
| 283 | KeepItemAndReviveCountDown | i32 m_second; int type |
| 286 | ActorNpcSuspended | int entityId; bool suspended; Vector3 pos |
| 287 | ActorNpcHeadInfoMultilang | int entityId; String msg; int lv; int time |
| 288 | ChangeApple | i32 cur; i32 max |
| 289 | ChangeQuicklyBuildBlockStatus | bool m_allowStatus; bool m_currStatus |
| 290 | AppleFresh | i32 time |
| 291 | PickUpEntityItem | int m_playerEntityId; int m_itemEntityId |
| 292 | PlayingSelectableAction | int m_entityId; int m_actionId; String m_langKey |
| 293 | AllowUseItemStatus | i32 m_status |
| 294 | UpdateSelectableAction | vector<i32>::type m_selectableAction |
| 295 | AppItemsSettingInfo | vector<BLOCKMAN::SelectableActionInfo>::type m_actionInfoList |
| 298 | UpdateGuideData | String data |
| 299 | BedWarHallLackChipTip | (no member definition in source) |
| 301 | AttackScore | i32 score; i32 scoreType |
| 302 | PlayerActionArea | vector<BLOCKMAN::ActionArea>::type m_areas |
| 303 | SyncEntityDecoration | i64 userId; i32 entityId; i32 nodeSize; i32 decorationId; bool isPlayAction; vector<String>::type nodeKeys; vector<ui64>::type nodeValues |
| 304 | SyncTakeDecoration | i32 playerEntityId; i32 decorationEntityId |
| 305 | SyncBlockCityManorManager | BLOCKMAN::BlockCityManorManager manorManager |
| 306 | SyncBlockCityPlayerInfo | BLOCKMAN::BlockCityPlayerInfo playerInfo |
| 307 | ShowBlockCityCommonTip | vector<BLOCKMAN::BlockCityPayment>::type pays; i32 type; String msg |
| 308 | SyncBlockCityStore | vector<BLOCKMAN::BlockCityStoreTab>::type stores |
| 309 | SyncBlockCityManorInfo | BLOCKMAN::BlockCityManorInfo manorInfo |
| 310 | SyncBlockCityBuyLackItems | BLOCKMAN::BlockCityBuyLackItems lackItems |
| 311 | BlockCityStorageOperation | (no member definition in source) |
| 312 | ShowRotateView | i32 id; i32 type |
| 313 | UpdateBlockCityItems | vector<BLOCKMAN::BlockCityStoreItem>::type items |
| 314 | CommonTip | i32 type; String tips |
| 315 | SyncClientPeerProp | String propertyList |
| 316 | PlaceBlocks | (empty payload) |
| 317 | CraftItemUpdate | (empty payload) |
| 318 | ShowSkyBlockInfo | int lv; i64 cur_exp; i64 max_exp; int island_lv; String area; bool is_max; bool isMaster |
| 319 | UpdateSkyBlockMainLineTaskData | int lv; int progressesLevel; int dareIsUnLock; String data; int taskType |
| 320 | SkyBlockDareTaskInfo | String data |
| 321 | ContentTipMsg | String messageLang; String titleLang |
| 322 | UpdateFurnaceTime | i16 blockPosX; i16 blockPosY; i16 blockPosZ; i32 time; i32 maxTime |
| 323 | ShowSkyShopInfo | int sortType; int lv; String priData |
| 324 | SynSellItemSuc | (empty payload) |
| 325 | SetMoveState | i32 state |
| 326 | SkyBlockRankData | String data |
| 327 | CanUseItemBucket | bool canUseItemBucket |
| 328 | SceneSettingInfo | vector<BLOCKMAN::SkyInfo>::type skyInfoList; String sunName; String moonName; int skyType; int cloudType; bool showSunAndMoon; bool showMeteor; bool showStarEffect |
| 329 | SceneSettingSwitch | int skyType; int cloudType; bool showSunAndMoon; bool showMeteor; bool showStarEffect |
| 330 | ShowUpdateProductInfo | (no member definition in source) |
| 331 | SkyBlockShowAppShopPage | i32 pageId |
| 332 | NotifyGetGoodsByItemId | i32 itemId; i32 meta; i32 num; String img |
| 334 | SyncBlockFortManorInfo | BLOCKMAN::BlockFortManorInfo manorInfo |
| 335 | ShowFlotTip | String msg |
| 336 | SyncBlockFortManorManager | BLOCKMAN::BlockFortManorManager manorManager |
| 337 | SyncBlockFortPlayerInfo | BLOCKMAN::BlockFortPlayerInfo playerInfo |
| 338 | SyncBlockFortStore | vector<BLOCKMAN::BlockFortStoreTab>::type stores |
| 339 | UpdateBlockFortItems | BLOCKMAN::BlockFortStoreItem items; i32 tabId |
| 340 | ShowBlockFortBuildingInfo | i32 id; i32 index |
| 341 | SyncBlockCityArchive | BLOCKMAN::BlockCityArchive archive |
| 342 | SyncBlockCityManorArea | vector<BLOCKMAN::BlockCityManorArea>::type manorAreas |
| 343 | SetPlayerElevator | i32 entityId; bool floor; bool isUse; float speed; i32 arriveFloor; i32 elevatorId; float arriveHeight |
| 344 | SyncBlockCityPackTab | BLOCKMAN::BlockCityHouseShopClassify packTab |
| 345 | SyncBlockCityElevatorArea | vector<BLOCKMAN::BlockCityElevatorArea>::type elevatorAreas |
| 346 | SyncBlockCityHouseShop | vector<BLOCKMAN::BlockCityHouseShopClassify>::type shops |
| 347 | SyncBlockCityWeekReward | vector<BLOCKMAN::BlockCityWeekReward>::type weekRewards |
| 348 | DBDataReady | (empty payload) |
| 349 | SyncCreatureTargetId | int EntityId; int TargetId |
| 350 | SyncBindEntity | int parentEntityId; int childEntityId; String nodeName; int idleActionId |
| 351 | SyncUnbindEntity | int childEntityId |
| 352 | SyncEntityConnection | i32 myEntityId; i32 parentEntityId; String nodeName; i32 idleActionId; vector<i32>::type childrenEntityId |
| 353 | RemoveSimpleEffect | String effectName |
| 354 | OpenCraftTable | (empty payload) |
| 356 | SyncUserRelation | vector<i64>::type friends |
| 357 | SyncGameWeather | i32 weatherType |
| 358 | SyncPlayerSprintChanged | i32 playerEntityId; bool isSprintInput |
| 359 | SpawnEntityItem | i32 entityId; i32 itemId; i32 itemMeta; i32 itemCount; i32 enchanted; PACKET_DETAIL::Vector3 position; PACKET_DETAIL::Vector3 motion |
