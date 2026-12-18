# 恐怖解謎遊戲 系統架構 v1（設計文件，無實作碼）

核心原則：**Server 權威**（答案、旗標、計時都只在 Server 判定），Client 只負責「顯示 + 送出操作」。

---

## 1. 模組與類別清單

### shared（Client / Server 共用）
| 類別 | 職責 |
|---|---|
| `Message` | 網路訊息信封：`type` + `data`(JSON 物件)，一行一則 |
| `MsgType` | 所有訊息類型的 enum（見第 2 節） |
| `JsonCodec` | Message ⇄ JSON 字串（包 Gson，全專案只此一處碰 JSON 函式庫） |
| `ScenarioConfig` | 讀入後的唯讀劇本資料（場景、物件、線索、對話、結局） |

### server
| 類別 | 職責 |
|---|---|
| `GameServer` | `ServerSocket` accept 迴圈；持有 `Map<房號, Room>`；建房/找房 |
| `ClientHandler` | 每條連線一個讀取執行緒：讀一行 → 解析 → 包成指令丟進所屬 Room 佇列；提供 `send()` |
| `Room` | 一間房的全部狀態與**單一執行緒事件迴圈**（`BlockingQueue` 消費者）；階段 LOBBY→PLAYING→ENDED；計時；廣播 |
| `Player` | 玩家 id、暱稱、角色、準備狀態、所在場景、對應 ClientHandler |
| `WorldState` | 本局可變狀態：已設旗標、已解謎題、物件可見性、場景變體 |
| `Puzzle` | 題目資料 + 前置條件 + 解開效果；`check(answer)` 委派給 Validator |
| `AnswerValidator`（介面）| 答案判定策略：`TextValidator`、`ChoiceValidator`、`SequenceValidator`（密碼鎖/順序） |
| `EffectApplier` | 把 JSON 的 effect（設旗標、顯示物件、換場景圖…）套到 WorldState 並產生 `WORLD_DELTA` |
| `ContentLoader` | 讀 `scenario.json` + `puzzles.json`，驗證 id 參照，產出 ScenarioConfig / Puzzle |

### client
| 類別 | 職責 |
|---|---|
| `ClientApp` | `main`、JFrame + CardLayout 切換 Login / Lobby / Waiting / Game / Result 面板；組裝依賴 |
| `NetClient` | Socket 連線；讀取執行緒收訊後用 `SwingUtilities.invokeLater` 交給 Dispatcher；`send()` |
| `MessageDispatcher` | 依 `MsgType` 通知已訂閱的面板（Observer） |
| `GamePanel` | 畫場景圖 + 熱區；滑鼠點擊 → 命中測試 → 送 `INTERACT` |
| `ChatPanel` | 聊天室與系統日誌（「A 破解了密碼鎖」） |
| `HudPanel` | 倒數計時、進度、隊友狀態 |
| `PuzzleDialog` / `ClueDialog` | 顯示線索 / 輸入答案 |
| `ClientState` | 本地鏡像：自己的 id、房間成員、目前場景、物件可見性 |

> 刻意不拆：RoomManager（併入 GameServer）、各階段 State 類別（enum 即可）。

### 執行緒模型（期中報告「執行緒安全佇列/派發器」的落實）
```
ClientHandler 讀取緒 ×4 ──put──▶ Room.queue (LinkedBlockingQueue) ──take──▶ Room 單一工作緒
計時器 ScheduledExecutor ──put(TICK)──┘                                  └─ 改 WorldState、廣播
```
Room 狀態**只被一條執行緒修改** → 不需到處加 `synchronized`；`send()` 對每個 socket 寫入加鎖即可。

---

## 2. TCP 訊息協定

- 傳輸：TCP、UTF-8、**一行一則 JSON**（`\n` 分隔，用 `BufferedReader.readLine()`）
- 信封：`{"type":"CHAT","data":{...}}`
- 錯誤一律回 `ERROR {code, msg, reqType}`

### Client → Server
| type | data | 說明 / Server 檢查 |
|---|---|---|
| `LOGIN` | `{name}` | 暱稱不可空/重複 |
| `ROOM_CREATE` | `{}` | 建房者為 host |
| `ROOM_JOIN` | `{code}` | 房存在、LOBBY 階段、未滿 4 |
| `ROOM_LEAVE` | `{}` | |
| `READY` | `{ready, roleId?}` | 角色不可重複 |
| `START` | `{}` | 僅 host；2~4 人且全員 ready |
| `INTERACT` | `{objectId}` | 物件須在該玩家場景且可見 |
| `SUBMIT` | `{puzzleId, answer}` | 前置條件成立、未解過 |
| `CHAT` | `{text}` | 長度上限 |

### Server → Client
| type | 對象 | data |
|---|---|---|
| `LOGIN_OK` | 本人 | `{playerId}` |
| `ROOM_STATE` | 房內全員 | `{code, hostId, phase, players:[{id,name,roleId,ready}]}` |
| `GAME_START` | 全員 | `{scenarioId, durationSec, assignments:{playerId: sceneId}, world:{...初始快照}}` |
| `CLUE` | 點擊者（或全員，依 shareMode）| `{clueId, text, image, by}` |
| `DIALOG` | 點擊者 | `{dialogId}`（文本 Client 已有，只傳 id） |
| `PUZZLE_OPEN` | 點擊者 | `{puzzleId, prompt, kind, options?}`（**不含答案**） |
| `PUZZLE_RESULT` | 全員 | `{puzzleId, ok, by}` |
| `WORLD_DELTA` | 全員 | `{flags:[...], objects:[{id,visible}], sceneVariants:[{sceneId,variant}], timeDelta?}` ← **動態環境變異同步** |
| `TIMER` | 全員 | `{remainSec}`（每 10 秒校正一次，Client 本地每秒遞減） |
| `CHAT` | 全員 | `{from, text, ts}` |
| `SYSTEM` | 全員 | `{text}`（例：「B 讓引擎重新發動了」） |
| `GAME_END` | 全員 | `{result:"ESCAPED"|"TIMEOUT", endingId, elapsedSec, stats:[{playerId,clues,solves,fails}]}` |
| `ERROR` | 本人 | `{code, msg, reqType}` |

斷線：ClientHandler 讀到 EOF → 丟 `PLAYER_LEFT` 進 Room 佇列 → 廣播 `ROOM_STATE`。不做重連（YAGNI）。

---

## 3. 外部 JSON Schema

檔案拆兩份：**`scenario.json`（Client + Server 都讀，展示用）**、**`puzzles.json`（只放 Server，含答案，防作弊）**。

### scenario.json
```json
{
  "id": "vanishing5min",
  "title": "消失的五分鐘",
  "durationSec": 900,
  "canvas": [960, 540],
  "roles": [
    { "id": "driver", "name": "駕駛", "sceneId": "car_front" }
  ],
  "roleMerge": { "2": [["driver","rear_l"], ["passenger","rear_r"]] },
  "scenes": [
    {
      "id": "car_front",
      "name": "駕駛座",
      "image": "img/car_front.png",
      "variants": { "red_fog": "img/car_front_red.png" },
      "objects": [
        {
          "id": "gps",
          "name": "導航",
          "rect": [120, 300, 80, 60],
          "visible": true,
          "requires": [],
          "action": { "type": "CLUE", "clueId": "c_gps" }
        }
      ]
    }
  ],
  "clues":   [ { "id": "c_gps", "text": "...", "image": "img/clue_gps.png", "share": "SELF" } ],
  "dialogs": [ { "id": "d_intro", "lines": [ { "speaker": "駕駛", "text": "..." } ] } ],
  "endings": [ { "id": "escape", "when": "WIN", "text": "...", "image": "img/end_escape.png" },
               { "id": "lost",   "when": "TIMEOUT", "text": "...", "image": "img/end_lost.png" } ],
  "timeline": [ { "atSec": 300, "effects": [ { "type": "MESSAGE", "text": "救護車鳴笛逼近…" } ] } ]
}
```
- `action.type`：`CLUE` | `PUZZLE`(puzzleId) | `DIALOG`(dialogId)
- `requires`：旗標陣列，**全部成立**才可互動（不做運算式語言）
- `share`：`SELF` 只給點擊者（逼玩家用聊天室傳話）/ `ALL` 全員
- `timeline`：選用；劇本沒有定時事件就不實作

### puzzles.json（Server only）
```json
[
  {
    "id": "p_speed",
    "kind": "TEXT",
    "prompt": "儀表板顯示最低限速是？",
    "options": [],
    "answer": ["120"],
    "requires": ["saw_sign"],
    "onSolve": [
      { "type": "SET_FLAG", "flag": "engine_on" },
      { "type": "SHOW_OBJECT", "objectId": "key" },
      { "type": "SCENE_VARIANT", "sceneId": "car_front", "variant": "red_fog" },
      { "type": "MESSAGE", "text": "引擎發出低鳴…" }
    ],
    "onFail": [ { "type": "TIME", "deltaSec": -30 } ]
  }
]
```
- `kind`：`TEXT`（填充，比對時去空白、忽略大小寫）| `CHOICE`（單選，answer 為選項 index）| `SEQUENCE`（密碼鎖/點擊順序，answer 為有序陣列）
- effect `type`：`SET_FLAG` | `SHOW_OBJECT` | `HIDE_OBJECT` | `SCENE_VARIANT` | `MESSAGE` | `TIME` | `WIN`
- 最終謎題的 onSolve 放 `WIN` 即觸發結算

---

## 4. 設計模式取捨

| 模式 | 用在哪 | 不用它的具體痛點 | 為何現在就需要 |
|---|---|---|---|
| **Strategy** | `AnswerValidator`（Text / Choice / Sequence） | `Puzzle.check()` 內 `if(kind==...)` 每加一種題型就改同一方法，判定邏輯與謎題資料糾纏、難單測 | 期中報告已承諾「單選、填充等多元題型統一介面」，現有 3 種，確定會用到 |
| **Command** | Server：每個 C2S `MsgType` 對應一個 Handler 物件（`Map<MsgType, Handler>`），ClientHandler 把訊息包成指令放入 Room 佇列 | Room 會長出 9+ 分支的巨型 switch，4 個組員同時改同一檔 → 合併衝突；且「放進佇列稍後執行」本身需要把操作封裝成物件 | 指令數已 9 個且分工開發；佇列化是執行緒安全設計的前提 |
| **Observer** | Client：`MessageDispatcher`，面板依 `MsgType` 訂閱 | `NetClient` 必須持有每個面板參考並逐一呼叫；`WORLD_DELTA` 同時影響 GamePanel/HudPanel/ChatPanel，新增面板就要改網路層 | 已有 ≥3 個面板共用同一訊息來源。注意：切換畫面時 `unsubscribe`；逐一 try/catch，單一面板出錯不影響其他 |
| **Producer–Consumer**（併發模式，非 GoF）| Room 的 `BlockingQueue` + 單一工作緒 | 4 條讀取緒直接改 Room：兩人同時送對答案 → 效果套兩次、旗標不一致；到處加 `synchronized` 易漏易死結 | 2~4 人同時操作是核心需求 |

### Singleton 評估 → **本專案不使用**
| 候選 | 天生只有一個？ | 結論 |
|---|---|---|
| `GameServer` | 否，剛好只有一個（測試時可能同 JVM 開兩個不同 port） | 不用，`main` 直接 new |
| `Room` | 否，多房 | 不用 |
| `ScenarioConfig` | 否，剛好一份劇本；未來可能多劇本選關 | 不用，建構子注入 |
| `NetClient` | 否，除錯時要在同一 JVM 開 4 個 Client 視窗模擬 4 人 | 不用 |

> 答辯句：「我們評估過 Singleton，所有候選都只是『剛好只有一個』，用了會造成隱藏依賴、無法在同一 JVM 測多房/多玩家，所以改在 `main()` 組裝並以建構子傳遞。」

### 評估後不採用
- **Factory Method**：Validator 只在 `ContentLoader` 一處依 `kind` 建立，一個 `switch` 就夠；無多種產品族。
- **State**（房間階段）：只有 3 階段，`enum` + 每個 Handler 開頭檢查 phase 即可。

---

## 5. 下一輪請提供的資訊

1. **角色**：角色清單（id、名稱、起始場景）；**2 人 / 3 人時角色如何合併**（誰兼誰的場景）。
2. **場景**：每個場景 id、名稱、圖片檔名；統一尺寸（建議 960×540）；有無變體圖（紅霧、熄燈、救護車燈光…）。
3. **可互動物件**：所屬場景、名稱、熱區座標 `x,y,w,h`（以原圖像素，可用小畫家量）、點了得到什麼（線索/謎題/對話）、一開始是否可見、出現條件。
4. **線索**：文字、圖片、只給點擊者還是全員看。
5. **謎題**：題型（填充/單選/密碼順序）、題目、選項、答案（可多個同義答案）、前置條件、解開後「哪個角色的畫面發生什麼變化」、答錯是否扣時。
6. **跨角色依賴**：一張表「A 在哪找到線索 → 給 B 解哪題」，這是非對稱合作的核心，我用來檢查有無死路。
7. **時間**：總時長；有無定時事件（例：剩 5 分鐘救護車鳴笛、紅霧加深）。
8. **結局**：逃脫/超時的文字與圖片；有無多結局條件。
9. **對話**：開場/過場對白（說話者 + 台詞）。

---

## v1.1 調整（依劇本，12/08）

| 項目 | v1 | v1.1 | 原因 |
|---|---|---|---|
| 場景歸屬 | 角色 → 場景 | **幕次(act) → 場景**；物件加 `roles` 欄位 | 四人同一背景，非對稱改由「誰看得到哪個熱區」實現 |
| 2~3 人 | roleMerge 合併場景 | 玩家可持有多個角色，看到聯集熱區 | 未選角色的線索自動併入，無需切換檢視 |
| 流程 | 單一 PLAYING | Room 依 act 推進：intro 對白 → 謎題 → outro 對白 → next | 劇本是 4 幕線性流程 |
| 作答 | 任何人可送 | 不變；`lead` 角色只在 UI 標示「主彙整」 | 佇列保證先到先判，第二個正確答案回 `已解開` |
| 答錯 | 只回 ok:false | `PUZZLE_RESULT` 帶 `answer`，全員看到錯誤嘗試 | 聊天室對齊時知道別人試過什麼 |
| 字幕 | — | Client 本地逐句播放；行內 `variant` 只換本地背景圖 | 不必每句走網路 |

新增訊息：
- S→C `ACT_CHANGE {actId, sceneId, dialogId}`
- C→S `DIALOG_DONE {dialogId}`：**所有在線玩家**都送出後 Server 進入下一步（斷線者不計，避免卡關）
- `GAME_START.assignments` 改為 `{playerId: [roleId...]}`

計時：`timerStartAct = act3`，前兩幕劇情不計時。

---

## v1.2 調整（純文字敘事＋隨機謎題，12/09）

- 圖片 5 張，只畫固定背景；隨機物件、鏡內異常、黑霧、白霜都由 Swing 疊加。
- 謎題答案改為 **Server 每局隨機生成**：`puzzles.json` 只放規則與數值範圍（`generator` + `params`），不放答案。
- 每題獨立倒數（森林 60 秒、鏡像 45 秒），超時直接進入對應失敗結局；取消全局 15 分鐘。答錯扣時改為 10 / 5 秒。
- `PUZZLE_OPEN` 改為**依角色單播**，每人只收到自己路口／鏡子的數值；解題者（森林阿北、鏡像阿安）收到作答介面，但全員都可送答案。
- 新 Strategy 實作：`ForestPathGenerator`、`MirrorCodeGenerator`（共用 `PuzzleGenerator` 介面：`generate(params, random) → {views, answer}`）。不用它的痛點：兩種生成規則完全不同，塞進同一個方法會出現大段 if/else，且無法用固定亂數種子單獨測試。
- 目前派發：**全伺服器一條佇列＋一條派發緒**（取代每房一條）。2~4 人、少量房間，一條就夠；之後若要支援大量房間再拆。
