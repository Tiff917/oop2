package shared;

/** 所有網路訊息類型。註解標示方向：C→S（Client 送）、S→C（Server 送）、內部（不走網路）。 */
public enum MsgType {
    // ===== C→S =====
    LOGIN,          // {name}
    ROOM_CREATE,    // {}
    ROOM_JOIN,      // {code}
    ROOM_LEAVE,     // {}
    READY,          // {ready, roleId?}
    START,          // {}  僅 host
    DIALOG_DONE,    // {dialogId}
    INTERACT,       // {objectId}
    PUZZLE_READY,   // {puzzleId}  討論階段按「開始倒數」；全員按下才開始計時
    SUBMIT,         // {puzzleId, answer}  森林 "E"；鏡像 "583"

    // ===== 雙向 =====
    CHAT,           // C→S {text}；S→C {from, text, ts}

    // ===== S→C =====
    LOGIN_OK,       // {playerId}
    ROOM_STATE,     // {code, hostId, phase, players:[{id,name,roles}]}
    GAME_START,     // {scenarioId, assignments:{playerId:[roleId]}}
    ACT_CHANGE,     // {actId, image, overlay}
    DIALOG,         // {dialogId}  Client 播完回 DIALOG_DONE
    CLUE,           // {clueId, by}
    PUZZLE_OPEN,    // {puzzleId, warning, rules, public, views, solverRole, isSolver, timeLimitSec}（依角色單播，不含答案；進入不計時討論）
    PUZZLE_START,   // {puzzleId, timeLimitSec}  討論結束，正式開始倒數
    PUZZLE_RESULT,  // {puzzleId, ok, by, answer, text}  text = 答對/答錯字幕
    WORLD_DELTA,    // {flags, objects, sceneVariants, timeDelta?}
    TIMER,          // {remainSec}
    SYSTEM,         // {text}
    GAME_END,       // {result:"CLEARED"|"FAIL", endingId, image, overlay, text}
    ERROR,          // {code, msg, reqType}

    // ===== 內部（Server 自己丟進 Room 佇列）=====
    PLAYER_LEFT,    // 連線中斷
    TICK            // 計時器每秒
}
