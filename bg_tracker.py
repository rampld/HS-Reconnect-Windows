import json
import os
import re
import threading
import time
import urllib.request
import tkinter as tk
from PIL import Image, ImageTk

from config import APPDATA_DIR
from i18n import LANG

HS_LOCALE = "ruRU" if LANG == "ru" else "enUS"
CARDS_CACHE_FILE = os.path.join(APPDATA_DIR, f"bg_cards_cache_{HS_LOCALE}.json")
ART_CACHE_DIR = os.path.join(APPDATA_DIR, "card_art")
CARDS_ALL_URL = f"https://api.hearthstonejson.com/v1/latest/{HS_LOCALE}/cards.json"
ART_CDN_URL = "https://art.hearthstonejson.com/v1/256x/{}.jpg"


class BgBoardTracker:
    def __init__(self, root: tk.Tk, enabled_getter):
        self.root = root
        self.enabled_getter = enabled_getter
        self.card_names = {}
        self.art_photos = {}
        self.art_loading = set()
        self.opponents = {}      # player_id -> {"name": str, "turn": int, "minions": list, "place": int}
        self.leaderboard = {}    # place (1..8) -> player_id
        self.in_bg_match = False
        self.in_combat = False
        self.hs_rect = None
        self.shown_pid = None

        os.makedirs(ART_CACHE_DIR, exist_ok=True)
        self.load_card_names_async()
        self.build_popup_window()
        self.root.after(120, self.poll_mouse_hover)

    def load_card_names_async(self):
        def worker():
            os.makedirs(APPDATA_DIR, exist_ok=True)
            if os.path.exists(CARDS_CACHE_FILE):
                try:
                    with open(CARDS_CACHE_FILE, "r", encoding="utf-8") as f:
                        self.card_names = json.load(f)
                except Exception:
                    pass
            need_dl = not os.path.exists(CARDS_CACHE_FILE) or (time.time() - os.path.getmtime(CARDS_CACHE_FILE) > 7 * 86400)
            if need_dl:
                try:
                    req = urllib.request.Request(CARDS_ALL_URL, headers={"User-Agent": "Mozilla/5.0"})
                    with urllib.request.urlopen(req, timeout=15) as resp:
                        raw = json.loads(resp.read().decode("utf-8"))
                    mapping = {c["id"]: c["name"] for c in raw if c.get("id") and c.get("name")}
                    if mapping:
                        self.card_names = mapping
                        with open(CARDS_CACHE_FILE, "w", encoding="utf-8") as f:
                            json.dump(mapping, f, ensure_ascii=False)
                except Exception:
                    pass

        threading.Thread(target=worker, daemon=True).start()

    def request_card_art(self, card_id: str):
        if not card_id or card_id in self.art_photos or card_id in self.art_loading:
            return
        self.art_loading.add(card_id)

        def worker():
            try:
                local_jpg = os.path.join(ART_CACHE_DIR, f"{card_id}.jpg")
                if not os.path.exists(local_jpg):
                    req = urllib.request.Request(ART_CDN_URL.format(card_id), headers={"User-Agent": "Mozilla/5.0"})
                    with urllib.request.urlopen(req, timeout=10) as resp:
                        data = resp.read()
                    with open(local_jpg, "wb") as f:
                        f.write(data)
                img = Image.open(local_jpg).convert("RGB").resize((84, 84), Image.LANCZOS)
                photo = ImageTk.PhotoImage(img)
                self.root.after(0, lambda: self._on_art_ready(card_id, photo))
            except Exception:
                pass
            finally:
                self.art_loading.discard(card_id)

        threading.Thread(target=worker, daemon=True).start()

    def _on_art_ready(self, card_id: str, photo):
        self.art_photos[card_id] = photo
        if self.shown_pid and self.win.state() != "withdrawn":
            self.render_opponent_popup(self.shown_pid)

    def build_popup_window(self):
        self.win = tk.Toplevel(self.root)
        self.win.withdraw()
        self.win.overrideredirect(True)
        self.win.attributes("-topmost", True)
        self.win.attributes("-alpha", 0.94)
        self.win.configure(bg="#161616", bd=1, relief="solid")

        self.header_lbl = tk.Label(
            self.win, text="", bg="#252525", fg="#f5e6c8",
            font=("Segoe UI", 9, "bold"), padx=10, pady=4
        )
        self.header_lbl.pack(fill=tk.X)

        self.cards_row = tk.Frame(self.win, bg="#161616", padx=6, pady=6)
        self.cards_row.pack()

    def update_game_rect(self, focused: bool, rect):
        self.hs_rect = rect if focused else None
        if not focused or not self.enabled_getter() or not self.in_bg_match or self.in_combat:
            self.hide_popup()

    def hide_popup(self):
        self.shown_pid = None
        if self.win.state() != "withdrawn":
            self.win.withdraw()

    def poll_mouse_hover(self):
        try:
            if self.enabled_getter() and self.in_bg_match and not self.in_combat and self.hs_rect:
                mx = self.root.winfo_pointerx()
                my = self.root.winfo_pointery()
                r = self.hs_rect
                w = max(200, r.right - r.left)
                h = max(150, r.bottom - r.top)
                rx = (mx - r.left) / float(w)
                ry = (my - r.top) / float(h)

                # Колонка портретов игроков в левой части экрана HS Battlegrounds (8 слотов по вертикали)
                if 0.012 <= rx <= 0.072 and 0.16 <= ry <= 0.80:
                    slot = int((ry - 0.16) / ((0.80 - 0.16) / 8.0)) + 1
                    slot = max(1, min(8, slot))
                    pid = self.leaderboard.get(slot)
                    if pid and pid in self.opponents:
                        if self.shown_pid != pid or self.win.state() == "withdrawn":
                            self.render_opponent_popup(pid)
                    else:
                        self.hide_popup()
                else:
                    self.hide_popup()
            else:
                self.hide_popup()
        except Exception:
            pass
        finally:
            self.root.after(100, self.poll_mouse_hover)

    def render_opponent_popup(self, pid: str):
        data = self.opponents.get(pid)
        if not data or not self.hs_rect:
            self.hide_popup()
            return
        self.shown_pid = pid
        opp_name = data.get("name", "Соперник")
        turn = data.get("turn", 1)
        minions = data.get("minions", [])

        self.header_lbl.config(text=f"⚔️ {opp_name} — последний бой (Ход {turn})")
        for w in self.cards_row.winfo_children():
            w.destroy()

        if not minions:
            tk.Label(self.cards_row, text="Пустой стол", bg="#161616", fg="#999999", font=("Segoe UI", 9), padx=12, pady=8).pack()
        else:
            for m in minions:
                cid = m.get("card_id", "")
                self.request_card_art(cid)
                card_box = tk.Frame(self.cards_row, bg="#222222", bd=1, relief="solid", padx=3, pady=3)
                card_box.pack(side=tk.LEFT, padx=3)

                photo = self.art_photos.get(cid)
                if photo:
                    tk.Label(card_box, image=photo, bg="#222222").pack()
                else:
                    tk.Label(card_box, text="🃏", bg="#2d2d2d", fg="#cccccc", font=("Segoe UI", 18), width=6, height=3).pack()

                c_name = self.card_names.get(cid, cid)
                if len(c_name) > 13:
                    c_name = c_name[:12] + "…"
                tk.Label(card_box, text=c_name, bg="#222222", fg="#f5e6c8", font=("Segoe UI", 7, "bold")).pack(pady=(2, 0))

                badges = []
                if m.get("shield"): badges.append("🛡")
                if m.get("taunt"): badges.append("🧱")
                if m.get("poison"): badges.append("☠️")
                if m.get("reborn"): badges.append("🔄")
                if m.get("windfury"): badges.append("🌪")
                b_str = "".join(badges)

                stats_lbl = tk.Label(
                    card_box,
                    text=f"{m.get('atk', 0)} / {m.get('hp', 0)} {b_str}".strip(),
                    bg="#2c2c2c", fg="#7CFC00", font=("Segoe UI", 8, "bold"), padx=4
                )
                stats_lbl.pack(fill=tk.X, pady=(2, 0))

        self.win.update_idletasks()
        r = self.hs_rect
        pw = self.win.winfo_reqwidth()
        tx = r.left + max(10, ((r.right - r.left) - pw) // 2)
        ty = r.top + int((r.bottom - r.top) * 0.035)
        self.win.geometry(f"+{tx}+{ty}")
        if self.win.state() == "withdrawn":
            self.win.deiconify()

    def feed_log_line(self, line: str, state: dict):
        if "CREATE_GAME" in line:
            state.clear()
            state.update({"entities": {}, "players": {}, "local_pid": None, "turn": 1, "recorded": False})
            self.opponents.clear()
            self.leaderboard.clear()
            self.in_bg_match = False
            self.in_combat = False
            self.root.after(0, self.hide_popup)
            return

        entities = state.setdefault("entities", {})
        players = state.setdefault("players", {})

        m_pl = re.search(r"Player EntityID=(\d+) PlayerID=(\d+) GameAccountId=.*Name=(.+)", line)
        if m_pl:
            pid, pname = m_pl.group(2), m_pl.group(3).strip()
            players[pid] = pname
            if "#" in pname and state.get("local_pid") is None:
                state["local_pid"] = pid
            return

        m_full = re.search(r"FULL_ENTITY - Creating ID=(\d+) CardID=([A-Za-z0-9_]+)", line)
        if m_full:
            eid, cid = m_full.group(1), m_full.group(2)
            entities[eid] = {"card_id": cid, "zone": "", "type": "", "controller": "", "atk": 0, "hp": 0}
            state["cur_eid"] = eid
            return

        m_show = re.search(r"SHOW_ENTITY - Updating Entity=(?:\[.*id=(\d+).*\]|(\d+)) CardID=([A-Za-z0-9_]+)", line)
        if m_show:
            eid = m_show.group(1) or m_show.group(2)
            cid = m_show.group(3)
            ent = entities.setdefault(eid, {"card_id": cid, "zone": "", "type": "", "controller": "", "atk": 0, "hp": 0})
            ent["card_id"] = cid
            state["cur_eid"] = eid
            return

        if line.strip().startswith("tag=") and state.get("cur_eid"):
            mt = re.search(r"tag=([A-Z0-9_]+) value=([A-Za-z0-9_]+)", line)
            if mt:
                self._apply_tag(entities[state["cur_eid"]], mt.group(1), mt.group(2), state)
            return
        state["cur_eid"] = None

        mtc = re.search(r"TAG_CHANGE Entity=(?:\[.*id=(\d+).*\]|(.+?)) tag=([A-Z0-9_]+) value=([A-Za-z0-9_]+)", line)
        if mtc:
            eid, raw_ent, tag, val = mtc.group(1), mtc.group(2), mtc.group(3), mtc.group(4)
            if tag == "TURN" and val.isdigit():
                state["turn"] = max(1, (int(val) + 1) // 2)
                state["recorded"] = False
            elif tag == "BOARD_VISUAL_STATE":
                self.in_bg_match = True
                self.in_combat = (val == "2")
                if val == "2" and not state.get("recorded"):
                    state["recorded"] = True
                    self._record_combat_board(state)
            elif tag == "PLAYER_LEADERBOARD_PLACE" and val.isdigit() and raw_ent:
                place = int(val)
                for pid, pname in players.items():
                    if pname == raw_ent.strip():
                        self.leaderboard[place] = pid
                        break

            if eid:
                ent = entities.setdefault(eid, {"card_id": "", "zone": "", "type": "", "controller": "", "atk": 0, "hp": 0})
                self._apply_tag(ent, tag, val, state)
            elif raw_ent and tag == "PLAYER_ID":
                players[val] = raw_ent.strip()

    def _apply_tag(self, ent: dict, tag: str, val: str, state: dict):
        if tag == "ZONE": ent["zone"] = val
        elif tag == "CARDTYPE": ent["type"] = val
        elif tag == "CONTROLLER": ent["controller"] = val
        elif tag == "ATK" and val.isdigit(): ent["atk"] = int(val)
        elif tag == "HEALTH" and val.isdigit(): ent["hp"] = int(val)
        elif tag == "DIVINE_SHIELD": ent["shield"] = (val == "1")
        elif tag == "TAUNT": ent["taunt"] = (val == "1")
        elif tag in ("POISONOUS", "VENOMOUS"): ent["poison"] = (val == "1")
        elif tag == "REBORN": ent["reborn"] = (val == "1")
        elif tag == "WINDFURY": ent["windfury"] = (val == "1")
        elif tag == "ZONE_POSITION" and val.isdigit(): ent["pos"] = int(val)
        elif tag == "BACON_HERO_CAN_BE_DRAFTED" and val == "1": self.in_bg_match = True

    def _record_combat_board(self, state: dict):
        entities = state.get("entities", {})
        players = state.get("players", {})
        local_pid = state.get("local_pid")
        opp_minions, opp_pid = [], None

        for ent in entities.values():
            if ent.get("zone") == "PLAY" and ent.get("type") == "MINION":
                ctrl = ent.get("controller")
                if ctrl and ctrl != local_pid and ent.get("card_id"):
                    opp_pid = ctrl
                    opp_minions.append(dict(ent))

        if not opp_minions or not opp_pid:
            return

        opp_minions.sort(key=lambda x: x.get("pos", 99))
        opp_name = players.get(opp_pid, f"Игрок #{opp_pid}")
        if "Bob" in opp_name or "Боб" in opp_name:
            return

        for m in opp_minions:
            self.request_card_art(m.get("card_id", ""))

        self.opponents[opp_pid] = {
            "name": opp_name,
            "turn": state.get("turn", 1),
            "minions": opp_minions,
        }
