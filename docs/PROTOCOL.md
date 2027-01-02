# The packet contract, read from the engine's own symbols

The first document that says **how many packets exist and what type each one carries**, without
decompiling a single instruction. It was produced by running `strings` over the shipped
`lib/arm64-v8a/libBlockMan.so` (38.8 MB) and parsing the C++ RTTI names it keeps: `enum class` template
parameters survive in `std::type_info` names, so every packet instantiation is a string.

**Method:** no executable was run, no code was disassembled or reconstructed. `strings` and a regex
over its output; the library was already extracted in this workspace for the triage in
[`APK.md`](APK.md). Grade **[V]** for the ids and payload type names below — they are literal
substrings. Grade **[I]** for everything about order of fields, encoding and semantics.

## 1. The two enums

| Direction | `enum class` | Ids found | Range | Typed | Void |
|---|---|---|---|---|---|
| client → server | `NETWORK_DEFINE::C2SPacketType` | **155** | 2–178 | 91 | 64 |
| server → client | `NETWORK_DEFINE::S2CPacketType` | **321** | 1–359 | 241 | 80 |

So the contract is **not** a small handshake plus a few game packets: it is a broad, mode-spanning id
space with **476 distinct packet ids** in total. The ids are near-contiguous with real gaps, which is
what an enum that grew over years and had entries retired looks like.

C2S ids:

```
2 3 4 5 6 7 8 9 10 11 12 13 15 16 17 19 20 21 22 23 24 26 27 28 29 30 31 32 33 34 35 36 37 38 39
41 42 44 45 46 47 48 49 50 51 52 56 57 58 59 60 61 62 63 64 65 66 67 68 69 70 71 72 73 74 75 76 77
78 79 80 81 82 83 84 85 86 87 88 89 92 93 94 95 97 98 99 100 101 102 109 110 111 112 113 114 115
116 117 118 119 120 121 122 123 124 125 126 127 128 129 130 131 132 133 134 135 137 138 139 140
141 143 144 145 146 147 148 149 150 151 152 153 154 155 156 157 158 160 161 162 163 164 165 166
167 168 169 171 172 174 175 176 177 178
```

S2C ids (wrapped):

```
1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 18 21 22 23 24 25 26 27 28 29 30 31 32 33 35 36 37 38 39 40
41 42 43 44 45 46 47 48 49 50 51 52 53 54 55 56 57 58 60 61 62 63 64 65 66 67 68 70 71 72 73 74
75 76 77 78 80 81 82 84 85 86 87 88 89 90 91 92 93 94 95 96 98 99 100 101 102 103 104 105 106 107
108 109 110 111 112 114 116 117 118 119 121 122 123 124 125 127 128 129 130 131 132 133 134 135
136 137 138 139 140 141 142 143 144 145 146 147 148 149 150 151 153 154 155 157 158 159 160 161
162 163 164 165 166 167 168 169 170 171 172 173 174 175 176 177 178 179 180 181 182 183 184 185
186 187 188 189 190 191 192 193 194 195 196 197 198 199 200 201 202 203 204 205 206 207 208 209
210 211 212 213 215 216 217 218 220 221 222 223 224 225 226 227 228 229 230 231 232 233 234 235
236 237 238 239 240 241 242 243 244 245 246 247 248 249 250 251 252 253 254 255 256 257 258 259
260 261 262 265 266 267 268 269 270 271 272 273 274 275 280 281 283 286 287 288 289 290 291 292
293 294 295 298 301 302 303 304 305 306 307 308 309 310 312 313 314 315 316 317 318 319 320 321
322 323 324 325 326 327 328 329 331 334 335 336 337 338 339 340 341 342 343 344 345 346 347 350
351 352 353 354 356 357 358 359
```

## 2. Payload types

Each id maps to a C++ payload type, recoverable from the template argument. The same shape appears
for both directions:

```
C2SPacket<C2SPacketType10, NETWORK_DEFINE::PacketPlayerActionType>
C2SPacket<C2SPacketType100, LORD::string>
C2SPacket<C2SPacketType11, int[3]>
```

Aggregated over the typed ids:

| Payload | C2S | S2C |
|---|---|---|
| `int` | 41 | 106 |
| `string` | 7 | 46 |
| `bool` | 6 | 15 |
| `float` | 2 | 11 |
| `float[3]` (position/velocity) | 6 | 6 |
| `int[3]` (block position) | 1 | 2 |
| `long` / `short` / `byte` / `int64` | 15 | 10 |
| `vector<T>` | 2 | 21 |
| named struct | 7 | 14 |
| void (no argument in the symbol) | 64 | 80 |

That is a plain, typed, field-based protocol — not a text protocol, and not generic key/value. Most
packets are a handful of scalars, and the vector packets are the bulk state sync.

## 3. The named payload structs — the real prize

The struct names show that **one id space serves every mode**, and a mode is a *message family*, not a
separate protocol:

- **client → server:** `PacketPlayerActionType` (10), `C2SPacketUseItemUseType` (19),
  `ManorHouse` (66, 69), `ManorFurniture` (67), `ManorMessage` (68), `RanchOperationType` (111),
  `vector<RanchCommon>` (117), `vector<long>` (150).
- **server → client:** `vector<TempChunk>` (5), `vector<RespawnGoods>` (80), `vector<int>` (89),
  `vector<ManorOwner>` (140), `ManorInfo` (148), `RanchHouse` (201), `RanchStorage` (202),
  `vector<RanchCommon>` (206, 207), `vector<RanchOrder>` (208), `vector<BlockDynamicAttr>` (239),
  `BulletinRank` (247), `vector<BirdStore>` (250), `vector<BirdPersonalStoreTab>` (251),
  `BirdBag` (252), `vector<BirdFood>` (255), `vector<BirdTask>` (256), `vector<BirdAtlas>` (257),
  `vector<BirdScope>` (260), `BirdGiftBag` (261), `vector<BirdBuff>` (266),
  `BirdPersonalStoreTab` (270), `vector<ActionArea>` (302), `BlockCityManorManager` (305),
  `BlockCityPlayerInfo` (306), `vector<BlockCityStoreTab>` (308), `BlockCityManorInfo` (309),
  `BlockCityBuyLackItems` (310), `BlockFortManorManager` (336), `BlockFortPlayerInfo` (337),
  `BlockCityArchive` (341), `vector<BlockCityManorArea>` (342),
  `vector<BlockCityElevatorArea>` (345), `vector<BlockCityHouseShopClassify>` (346),
  `vector<BlockCityWeekReward>` (347).

Two consequences worth stating:

1. **`RespawnGoods` and `TempChunk` are server→client payloads**, so chunk streaming and the revive
   shop are part of the same protocol as the match — this is the LAN contract, not a web API.
2. **`Bird*`, `BlockCity*`, `Ranch*`, `Manor*`, `BlockFort*` families share the id space.** A mode is a
   set of structs and handlers under one global enum, which matches the "a mode is data plus a named
   script" finding in [`MAPPACK.md`](MAPPACK.md) §1.

Also present: `C2SDataPacketFactory` and `C2SPacketBase`/`C2SPacketBase<T>` in the same strings, i.e.
there is a factory that turns a raw frame into a typed packet by id. Finding that table's contents
would give the id → class mapping *with field order*, which the RTTI names alone do not.

## 4. What this settles

- **The packet contract has a fixed, small id space per direction** — 155 up, 321 down — so a LAN
  server cannot be written without honouring them, but it now has an enumeration to start from. This
  directly reduces [`PLAN.md`](PLAN.md) §9 question 2 from "unknown" to "ids and payload types known".
- **Payload kinds are known** for 332 ids: scalar, position, string, vector-of-struct.
- **Mode messages are structs in a shared enum**, so "more minigames" does not need a second protocol.
- **`TempChunk` on S2C confirms world streaming is in-band**, consistent with `resourcesv2/v3` overlay
  loading in [`APK.md`](APK.md) §5.

## 5. What this does not settle

- **Field order, sizes on the wire, and framing** — RTTI gives the argument *type*, not the layout.
  The `JRKNS_12placeholders...` suffixes are handler-signature placeholders, not payload fields.
- **Which ids are live.** The enum includes retired entries; the factory's switch or a capture is
  needed to know which are actually sent.
- **Compression and encryption.** `inflate 1.2.11` (zlib) and a full OpenSSL/AES string table are in
  the library, but OpenSSL is statically linked for HTTPS and zlib is used for resources — neither is
  evidence that game packets are compressed or encrypted in this build. **[I]**
- **Semantics** of any id (what `C2SPacketType37` means) beyond its payload type.

## 6. Next measurements

- [ ] Parse the mangled handler signatures for a sample of ids to recover parameter lists (this is
      still `nm`-level symbol reading, not disassembly).
- [ ] Locate `C2SDataPacketFactory` / `S2CPacketFactory` strings near their registration tables to
      recover id → class names.
- [ ] Cross-check ids against the Lua-facing packet names in `ClientGame/**/packet/*.lua`
      (`sendBuyRespawn` and friends) to attach meaning to a few ids.
- [ ] Keep the capture question open: none of this replaces a live capture for framing.


## 7. Wire format and dispatch (from volkr-src source)

Source: `volkr-src/dev/logic/Src/Network/` (engine 10068). Grades [V] for mechanism; [I] for 1.24.4 retail.

### 7.1 Transport

- RakNet over UDP. Server listens on `m_localPort` (default `19130`, from ScriptSetting.csv). Client connects to host:port from `ScriptSetting` or dispatch `gAddr`.
- RakNet `Startup(1, ...)` on client (1 connection), `Startup(maxPlayers, ...)` on server.
- Timeout: client 10 s, server 10 s (`SetTimeoutTime`); `m_recvedTimeoutThreshold = GetTimeoutTime * 7`.
- Occasional ping enabled via `enableRaknetPing()`.

### 7.2 Framing (normal data)

- RakNet message id `ID_NORMAL_DATA = ID_USER_PACKET_ENUM + 1 = 135` (0x87) is the first byte of every game message.
- A single RakNet packet may batch several `DataPacket`s in one `ID_NORMAL_DATA` message: `handleNormalData` loops while unread bits remain, reading one `packetId` (ui16, 7-bit varint) + payload each.
- `paddingSize = rakPacket->length*8 - rakPacket->bitSize` is reserved; loop stops when unread bits <= paddingSize.
- On send, `RaknetSession::sendPacket` writes `packet.pid()` (ui16 varint) + encoded payload into a `BitStream`, then appends to a per-channel buffer (`m_bufferedSendData[channel]`). When buffer + payload exceeds `MAX_MESSAGE_SIZE` (576-40-8-4-10-64 = 450 bytes), the buffer is flushed first.
- The first packet in a buffer gets a leading `ID_NORMAL_DATA` byte. Reliability: channel 0 = RELIABLE, others = RELIABLE_ORDERED. Priority HIGH.
- Flush happens every `m_sendFrameTime` (or on `m_forceFlush`), writing each channel's buffer via `RakPeerInterface::Send`.

### 7.3 Packet id and payload encoding

- `packetId` is `ui16` written with `Serializer::write(ui16)` -> 7-bit varint (unsigned integral path): 1 byte for ids < 128, 2 bytes for 128..16383.
- Payload fields follow `DEFINE_NETWORK_SERIALIZER` / `_SERIALIZE_MEMBER` order, written by `Serializer`:
  - unsigned integers: 7-bit varint (LEB128 style, continuation bit 0x80).
  - signed integers: zigzag then varint.
  - `bool`: 1 bit? Actually `stream->Write(bool)` (RakNet bit).
  - `bool8`: written as ui8.
  - `string`/`String`: ui32 length (varint) then raw bytes.
  - `float`/`Real`: 4 bytes raw.
  - `Vector3`/`Vector3i`: 3 scalars.
  - containers (`vector<T>`): ui32 size then elements.
  - encodable classes (netWrite/netRead): recursive.
- `DataPacket::channel()` returns channel (0..5); `pid()` returns the enum value.

### 7.4 Factory and dispatch

- `C2SDataPacketFactory` / `S2CDataPacketFactory` extend `UFactory<DataPacket, ui16>`: `create(ui16 id)` instantiates the registered packet class by id. Server uses C2S factory (expects client packets); client uses S2C factory.
- Packet classes are registered at static init via `AutoRegisterPacketC2S.h` / `AutoRegisterPacketS2C.h`.
- On receive, `handleNormalData` calls `factory->create(packetId)`; if null, logs "unknown packet id" and returns (drops the rest of the batch). Then `decode(&stream)`.

### 7.5 Channel and reliability

- 6 channels (`MAX_CHANNEL = 6`). Channel 0 = unreliable-ish? Actually channel 0 RELIABLE, others RELIABLE_ORDERED. Used to separate ordered streams (movement vs chat etc.).

### 7.6 Timeout / liveness

- `networkThreadMainLoop` sets `m_isAlive = (now - lastRecvedPacketTime < recvedTimeoutThreshold)`. `isAlive()` exposed for health checks. This is the source of "Network is abnormal" style symptoms when the server dies: RakNet closes -> ID_CONNECTION_LOST -> session erased -> onDisconnect -> toast.

### 7.7 Packet catalog

Full id->name->payload table: `docs/PACKET_CATALOG.md`.
