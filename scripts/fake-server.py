#!/usr/bin/env python3
"""A small fake Antresol server for driving the apps by hand (an emulator or a device).

    scripts/fake-server.py [--port 8421] [--host 0.0.0.0] [--trailer <YouTube id>] [--rebuild-after <pages>] [--addons] [--kid] [--requests] [--family] [--resume-family] [--lyrics] [--long-titles]
    scripts/fake-server.py --addons --cards
    scripts/fake-server.py --addons --offers --catalog [--lang ru] [--long-titles]
    scripts/fake-server.py --addons --long-season 12
    scripts/fake-server.py --books [--lang ru]

It answers what test-fixtures' FakeServer answers (passwordless profiles, one with a photo, home, grids, a film and
a series page, trailers) with the same JSON, plus live channels and the programme guide. In an
emulator the address is http://10.0.2.2:8421 (type it: the server screen also finds the real
servers of the home network). The port is not 8420, the one the live tests (ANTRESOL_TEST_SERVER=1)
look for a real server on. Nothing plays except the server-played trailer of «Movie 1» (its
«Teaser» has no `play`, so it opens the embedded YouTube player with --trailer's video) and the music.

Music is one album («Golden Hours» by «Northern Static», three tracks) under Music in the top menu.
The tracks are 60 s WAV melodies made here from sine waves (Python's standard library only, rendered on
the first request of each track), served from `/api/tracks/<id>/stream` with Range support, so they
play with sound, seek, and keep playing in the background. Stars are kept for the run; plays are
accepted and forgotten; no track has lyrics unless --lyrics: «Morning Light» then has synced ones (an empty first line, a
sung stretch, two instrumental lines in a row, an empty last line, as LRC files from the public lyrics service often do),
«Slow Tide» plain ones with blank lines between the stanzas; --long-titles gives «Morning Light» a title too long for one line.

The guide is one fixed schedule per channel (it depends on the channel and the UTC day the script
was started on: it stays as it is when midnight passes during a run), cut
into pages the way the server's `epgGrid` does: the schedule entries that overlap [from, from+hours),
then the parts of one film (same item, another file, back to back) joined into one programme whose
id is its first entry IN THE PAGE. So a programme across a page edge is sent by both pages, and a
film in parts (channel 1 shows nothing else) comes cut differently by each: with another end, or
with another id and start.

With --rebuild-after N the schedule is rebuilt once, after the Nth guide page was answered, the way
the server does it (a file went missing, an external title failed): the entries that start an hour
or more after that moment are dropped and made again from there, numbered on from the last one
kept. So the pages asked for later have other titles and times under ids the earlier pages used.

«Отдельная история на этом устройстве»: `GET /api/me/managed`, `POST /api/me/managed`,
`PUT /api/me/devices/current/history` and the `history` of `GET /api/me/devices` / `deviceHistory` of
`/api/me` answer as the server does, kept for the run (one history, «Living Room», to start with; a
history switched off with merge=false comes back on the next switch on without an account). Home's
Continue Watching is another one while the device writes a separate history, so a reload shows. With
--kid the profile is a kid's: the writes answer 403.

With --addons the server has one addon, "alpha", speaking the `x/app` protocol: a way to watch (the first
time it opens a choice of a source and a quality, then it plays at once with what was picked; holding it
chooses again), a way that keeps a copy on the server (a ring shows how far it is and «Cancel» stops it), a
title search (one title of the library, one that is not: its page comes from `GET /api/title`) and the
core's input player for what the way plays (the trailer clip). Without the flag the server has no addons.

With --cards (and --addons) the addon's search section is «From a link», and a search text starting with `http` is
answered with search cards (core's sample: one idle, one working, one in the library, one failed, and broken ones the
apps drop). A card's button opens a choice of a quality; picking one starts a run that takes half a minute and ends
with «Open» (`GET .../state?ref=`), unless it is cancelled.

With --offers (and --addons) a title off the library has offers (`POST /api/title/{kind}/{tmdbId}/offers`): four rows,
one of them to be prepared first; with --long-titles the first row's voice is a long one, and with --lang ru the title and
its page are a long Russian one. With --catalog (and --addons) the addon has a catalogue for films and series: 27 genres, sections,
30 titles a page with an empty page after the first («Documentary»: a title in every third page); a title opens the page of the film off the library, the second one has
no TMDB title and opens the way's steps.

With --books the library has two small books made here, an EPUB and an FB2, on the Books tab and in Home's Continue
Watching: `GET /api/books/{id}` with the place saved, `GET /api/stream/{fileId}` (only with the sign-in's token in the
Authorization header) and `GET`/`PUT /api/progress/{id}`: what is put is kept for the run, stamped and printed (a `PUT`
from outside is another device reading on). The EPUB's first chapter tries
to run scripts and to load a remote picture: a reader that lets it says «SCRIPT RAN» or shows an error.

With --long-season N the first season of «The Test Show» has N episodes (a row longer than the screen).

With --requests the server has kids' requests open («Попросить»): a kid profile (--kid) searches the catalogue
(`GET /api/requests/search`: a film and a series off the library, a film above its age limit, one album), asks
(`POST /api/requests`), and sees its own requests (`GET /api/requests/mine`) and the state of a title on its page
(`kidRequest` of `GET /api/title`); an administrator (no --kid) gets the list to answer (`GET /api/requests`,
`/count`, `POST /{id}/approve`, `/{id}/decline`). Three requests of the kid «Sam» are there to start with (waiting,
approved, declined with a reason); what is asked or answered is kept for the run.

With --family other profiles have places in the library's titles («Семья»): `GET /api/items/{id}/family` lists them for
«The Test Show» (Sam in the middle of S1 E2, Robin at the start of S1 E3, Kim with everything seen), for one of its episodes
(who is in that one) and for «Movie 1» (Sam and Robin at different minutes); a kid gets nobody. `POST /api/progress/{id}/adopt`
copies one profile's unfinished place into this profile's own, which `GET /api/progress/{id}` then answers (kept for the run).
Nothing of the library plays (see above), so continuing opens the player at its error page: what shows is the line, the list
and the requests the app makes.

With --resume-family (it implies --family) the places are those of the TV player's start prompt instead: «Movie 1» has only
Daria at 1:12:40 (this profile's first time: «Play» and her row); «Movie 2» is where this profile is at 34:10, with Sam at 20:00 and
Daria at 1:12:40 (the prompt has «Resume», two rows and «From Beginning»); «The Test Show» plays its second episode, where this
profile is at 8:20, Sam at 20:00, and Daria is in the fourth episode at 12:40 (her row names it: «S1 E4»).
"""
import argparse
import io
import json
import math
import re
import struct
import sys
import time
import threading
import zipfile
import zlib
from array import array
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

SERVER_ID = "fedcba9876543210fedcba9876543210"
ME = {"id": 1, "name": "Alex", "avatar": "grad-3", "photo": "/api/profiles/1/photo?v=1", "hasPassword": False,
      "isAdmin": True, "isKid": False}
# Alex has a photo (the server's address, versioned by the upload); Sam has none and keeps the letter.
PROFILES = [{"id": 1, "name": "Alex", "avatar": "grad-3", "photo": ME["photo"], "hasPassword": False},
            {"id": 2, "name": "Sam", "avatar": "grad-5", "hasPassword": False}]
SERIES, MOVIE, EPISODES = 500, 100, list(range(601, 607))
SERIES_TMDB, MOVIE_TMDB, OUTSIDE_TMDB = 1399, 603, 9001
# --addons: the protocol of one addon, "alpha"; what its ways remember and do is kept for the run.
addon = {"on": False, "remembered": False, "keep": {"since": None}, "offers": False, "catalog": False, "long": False}
# --long-season: the episodes of the first season past the fourth are numbered by these ids.
season_one = {"episodes": 4}
MORE_EPISODES = 700
# --cards: what each search card's way "fetch" is doing, by the card's ref: when its run started, or None (cancelled).
cards = {"on": False, "runs": {}}
CARDS_SAMPLE = Path(__file__).resolve().parent.parent / "core/src/test/resources/api-samples/app-search-cards.json"
CARD_RUN_SECONDS = 30
# --family: the other profiles' places in the library's titles, and the places this profile took from them (item id -> (position, duration)).
family_state = {"on": False, "taken": {}, "resume": False}
# --lang: the profile's interface language (the apps show their words in it).
ui_language = [""]
# --requests: kids' requests, by kind|key (see kid_requests_answer).
requests_state = {"on": False, "next": 4, "items": {}}
BLOCKED_TMDB, OUTSIDE_SERIES_TMDB = 9009, 9002
# The titles of the kid's catalogue by TMDB id (a title page names itself from here).
CATALOGUE = {9001: "Far Away Film", 9002: "Far Away Show", 9003: "Another Far Film", 9004: "Brand New Film", BLOCKED_TMDB: "Grown-up Film"}
CAST = [{"name": n, "character": c, "photo": "/api/images/cast/" + n.replace(" ", "%20")}
        for n, c in [("Ada Lovelace", "The Countess"), ("Alan Turing", "The Mathematician"), ("Grace Hopper", "The Admiral")]]
CLIP = Path(__file__).resolve().parent.parent / "test-fixtures/resources/trailer-sample.mp4"
MIN = 60_000
# Names of the categories --categories makes (a playlist's group titles).
GROUPS = ["Movies", "Series", "News", "Sports", "Kids", "Music", "Documentary", "Entertainment", "Comedy", "Science", "Travel", "Cooking"]
# Programme lengths (minutes) a channel cycles through; channel 1 is films in two parts.
LENGTHS = [[50, 50], [45, 25, 120, 30], [50, 95, 10, 45], [70, 145, 25], [15, 30, 15, 60], [120, 90], [105, 45, 30], [25, 25, 50, 20]]
favorites = {2}
last_channel = [3]
# --channels / --categories: a big playlist. The channel count (the 8 programme patterns repeat) and the
# category names, in blocks of consecutive channel numbers like a playlist's groups (None: Films/Series by parity).
big = {"channels": len(LENGTHS), "categories": None, "legacy": False}
# The AI topics (code, name) a big playlist's channels get, as the server's categories (ids ai:<code>).
AI_TOPICS = [("news", "News"), ("sport", "Sport"), ("movies", "Movies"), ("kids", "Kids"), ("music", "Music"), ("documentary", "Documentary")]
# --live-hls: the directory of an HLS stream (index.m3u8 and its segments) every channel plays; None: channels do not play.
live_hls = [None]
# The schedule's day: fixed for the run.
DAY = datetime.now(timezone.utc).replace(hour=0, minute=0, second=0, microsecond=0)
# --rebuild-after: guide pages still to answer before the rebuild (None: never), and when it happened (ms).
rebuild = {"pages_left": None, "at": None}


def movie_card(i, **extra):
    return {"id": i, "kind": "movie", "title": f"Movie {i - MOVIE + 1}", "year": 2000 + i % 20, "badges": ["1080p"],
            "poster": f"/api/images/local/{i}/poster", "backdrop": f"/api/images/local/{i}/backdrop", **extra}


def series_card(i=SERIES, title="The Test Show"):
    return {"id": i, "kind": "series", "title": title, "year": 2021, "logo": f"/api/images/local/{i}/logo",
            "poster": f"/api/images/local/{i}/poster", "backdrop": f"/api/images/local/{i}/backdrop"}


def episode_card(i, season, number, **extra):
    return {"id": i, "kind": "episode", "title": f"Episode {number}", "subtitle": f"The Test Show · S{season}:E{number}",
            "poster": f"/api/images/local/{SERIES}/poster", "backdrop": f"/api/images/local/{SERIES}/backdrop",
            "thumb": f"/api/images/frame/{i}", "seriesId": SERIES, "seasonNo": season, "episodeNo": number,
            "season": season, "episode": number, "durationMs": 2700000, **extra}


# The device's separate history: the person's managed accounts, the one this device writes into
# (None: the profile's own), and the one it had before «Оставить» (switched on again without an account).
history = {"accounts": [{"id": 20, "name": "Living Room", "avatar": "grad-2"}], "next": 21, "current": None, "kept": None}


def history_ref():
    found = next((a for a in history["accounts"] if a["id"] == history["current"]), None)
    return {"id": found["id"], "name": found["name"]} if found else None


def managed_list():
    device = {"id": 1, "kind": "native", "name": "Android TV", "model": "Emulator"}
    return {"items": [{**a, "devices": [device] if a["id"] == history["current"] else []} for a in history["accounts"]]}


def switch_history(body):
    """`PUT /api/me/devices/current/history` {separate, accountId} or {separate: false, merge}."""
    if body.get("separate"):
        wanted = body.get("accountId") or history["kept"]
        if wanted and not any(a["id"] == wanted for a in history["accounts"]):
            return 404, {"error": "No such history"}
        if not wanted:
            wanted = new_account("Android TV")["id"]
        history["current"] = wanted
    else:
        was, history["current"] = history["current"], None
        # merged: the account goes (no other device writes into it here); kept: it comes back when switched on
        if body.get("merge") and was:
            history["accounts"] = [a for a in history["accounts"] if a["id"] != was]
            history["kept"] = None
        else:
            history["kept"] = was
    return 200, {"id": 1, "history": history_ref()}


def new_account(name):
    account = {"id": history["next"], "name": name, "avatar": "grad-4"}
    history["next"] += 1
    history["accounts"].append(account)
    return account


def tracked_cards():
    """«Вышло новое» as the server sends it: a followed title in the library is its own card; one off the library is
    the TMDB title with id 0 (the apps cannot open it), so two of them share kind and id."""
    off = [{"id": 0, "kind": "series", "title": title, "subtitle": "S2 · E1", "poster": "", "tmdbKind": "series",
            "tmdbId": tmdb, "season": 2, "episode": 1} for title, tmdb in [("Far Away Show", 9001), ("Another Far Show", 9002)]]
    return [series_card()] + off + [{"id": 0, "kind": "movie", "title": "Far Away Film", "tmdbKind": "movie", "tmdbId": 9003}]


def home():
    # Another history has another Continue Watching: what this device watched on its own.
    resume = [movie_card(MOVIE + 10, progress=0.6)] if history["current"] else [episode_card(EPISODES[1], 1, 2, progress=0.4), movie_card(MOVIE, progress=0.3)]
    if books_state["on"]:
        resume = [book_card(EPUB_BOOK)] + resume
    return {"hero": [series_card()], "shelves": [
        {"id": "continue", "title": "Continue Watching", "cards": resume},
        {"id": "tracked-new", "title": "New Releases", "cards": tracked_cards()},
        {"id": "recent-series", "title": "New Series", "cards": [series_card()]},
        {"id": "recent-movies", "title": "New Movies", "cards": [movie_card(MOVIE + i) for i in range(6)]}]}


def first_season():
    return EPISODES[:4] + [MORE_EPISODES + n for n in range(5, season_one["episodes"] + 1)]


def item(i):
    if i == SERIES:
        seasons = [{"id": SERIES + s, "number": s, "title": f"Season {s}", "episodes": [episode_card(e, s, n + 1) for n, e in enumerate(ids)]}
                   for s, ids in ((1, first_season()), (2, EPISODES[4:]))]
        return {**series_card(), "overview": "A test series about testing things on a television.", "genres": ["Drama", "Comedy"],
                "rating": "16+", "cast": CAST, "seasons": seasons, "next": episode_card(EPISODES[1], 1, 2, progress=0.4),
                **({"tmdbId": SERIES_TMDB} if addon["on"] else {})}
    if i in first_season()[4:]:
        number = i - MORE_EPISODES
        return {"id": i, "kind": "episode", "title": f"Episode {number}", "subtitle": f"Test Show · Season 1, Episode {number}", "seriesId": SERIES,
                "files": [{"id": i + 1000, "durationMs": 2700000}]}
    if i in EPISODES:
        # The server names an episode's context «Show · Season 1, Episode 2» in the profile's language (the start prompt shows it).
        season, number = (1, EPISODES.index(i) + 1) if EPISODES.index(i) < 4 else (2, EPISODES.index(i) - 3)
        context = f"Test Show · Сезон {season}, серия {number}" if ui_language[0] == "ru" else f"Test Show · Season {season}, Episode {number}"
        return {"id": i, "kind": "episode", "title": f"Episode {number}", "subtitle": context, "seriesId": SERIES,
                "files": [{"id": i + 1000, "durationMs": 2700000}]}
    return {**movie_card(i), "overview": "A test movie.", "genres": ["Adventure"], "runtime": 104, "cast": CAST,
            "files": [{"id": i + 1000, "durationMs": 6240000, "audio": [], "subs": []}], "actions": {"play": True},
            **({"tmdbId": MOVIE_TMDB + (i - MOVIE)} if addon["on"] else {})}


# --resume-family: this profile's own places (item id -> (position, duration)), before it takes any.
RESUME_OWN = {MOVIE + 1: (34 * MIN + 10_000, 104 * MIN), EPISODES[1]: (8 * MIN + 20_000, 45 * MIN)}


def family_places():
    """The other profiles' places by the item they are in: (user id, name, avatar, item, position ms, duration ms, finished, next, season,
    episode, how many episodes done, minutes ago)."""
    if family_state["resume"]:
        daria, sam = ("Дарья", "Сэм") if ui_language[0] == "ru" else ("Daria", "Sam")
        return [
            (5, daria, "grad-4", MOVIE, 72 * MIN + 40_000, 104 * MIN, False, False, 0, 0, 0, 90),
            (2, sam, "grad-5", MOVIE + 1, 20 * MIN, 104 * MIN, False, False, 0, 0, 0, 30),
            (5, daria, "grad-4", MOVIE + 1, 72 * MIN + 40_000, 104 * MIN, False, False, 0, 0, 0, 300),
            (2, sam, "grad-5", EPISODES[1], 20 * MIN, 45 * MIN, False, False, 1, 2, 1, 120),
            (5, daria, "grad-4", EPISODES[3], 12 * MIN + 40_000, 45 * MIN, False, False, 1, 4, 3, 15),
        ]
    return [
        (2, "Sam", "grad-5", EPISODES[1], 20 * MIN, 45 * MIN, False, False, 1, 2, 1, 120),
        (3, "Robin", "grad-2", EPISODES[2], 0, 0, False, True, 1, 3, 2, 26 * 60),
        (4, "Kim", "grad-6", EPISODES[5], 40 * MIN, 45 * MIN, True, False, 2, 4, 6, 5 * 24 * 60),
        (2, "Sam", "grad-5", MOVIE, 34 * MIN, 104 * MIN, False, False, 0, 0, 0, 120),
        (3, "Robin", "grad-2", MOVIE, 71 * MIN, 104 * MIN, False, False, 0, 0, 0, 26 * 60),
    ]


def family_json(item_id, kid):
    """`GET /api/items/{id}/family`: nobody for a kid; the series lists everyone at their episode, an episode or a film who is in it."""
    members = []
    for user, name, avatar, at, position, duration, finished, nxt, season, episode, done, ago in family_places():
        if kid or not (item_id == SERIES and at in EPISODES or item_id == at):
            continue
        stamp = (datetime.now(timezone.utc) - timedelta(minutes=ago)).strftime("%Y-%m-%dT%H:%M:%SZ")
        member = {"userId": user, "name": name, "avatar": avatar, "isKid": False, "itemId": at, "positionMs": position, "durationMs": duration,
                  "fraction": 1.0 if finished else (position / duration if duration else 0), "finished": finished, "updatedAt": stamp}
        if season:
            member.update({"season": season, "episode": episode, "title": f"Episode {episode}"})
        if at in EPISODES:
            member.update({"done": done, "total": 6} if item_id == SERIES else {})
        if nxt:
            member["next"] = True
        members.append(member)
    return {"members": sorted(members, key=lambda m: m["updatedAt"], reverse=True)}


def progress_json(item_id):
    position, duration = family_state["taken"].get(item_id) or (RESUME_OWN.get(item_id, (0, 0)) if family_state["resume"] else (0, 0))
    if not position:
        return {"positionMs": 0, "durationMs": 0, "finished": False}
    return {"positionMs": position, "durationMs": duration, "finished": False, "locator": "", "fraction": position / duration,
            "updatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}


def adopt_answer(item_id, body, kid):
    """`POST /api/progress/{id}/adopt`: the profile's unfinished place in the item becomes this profile's own (404 when there is none)."""
    for user, _name, _avatar, at, position, duration, finished, nxt, *_rest in family_places():
        if at == item_id and user == body.get("userId") and not (kid or finished or nxt or position <= 0):
            family_state["taken"][item_id] = (position, duration)
            return 200, progress_json(item_id)
    return 404, {"error": "Not found"}


def trailers(i, embed_key):
    if i != MOVIE:
        return {"trailers": []}
    base = {"site": "YouTube", "lang": "en", "official": True}
    return {"trailers": [
        {**base, "name": "Official Trailer", "key": "movieTrailer1", "type": "Trailer", "url": "https://www.youtube.com/watch?v=movieTrailer1", "play": "/api/trailers/movieTrailer1/play"},
        {**base, "name": "Teaser", "key": embed_key, "type": "Teaser", "url": "https://www.youtube.com/watch?v=" + embed_key}]}


# A title logo is a wordmark: white 5x7 letters on nothing, wider than any box the apps put it in.
LOGO_GLYPHS = {
    "T": ["XXXXX", "..X..", "..X..", "..X..", "..X..", "..X..", "..X.."],
    "E": ["XXXXX", "X....", "X....", "XXXX.", "X....", "X....", "XXXXX"],
    "S": [".XXXX", "X....", "X....", ".XXX.", "....X", "....X", "XXXX."],
    "H": ["X...X", "X...X", "X...X", "XXXXX", "X...X", "X...X", "X...X"],
    "O": [".XXX.", "X...X", "X...X", "X...X", "X...X", "X...X", ".XXX."],
    "W": ["X...X", "X...X", "X...X", "X.X.X", "X.X.X", "XX.XX", "X...X"],
    " ": ["....."] * 7,
}


def logo_mask(text="TEST SHOW", scale=4, pad_x=24, pad_y=10):
    """The rows of a wordmark: True where a letter is, with its size (width, height)."""
    cols = len(text) * 6 - 1
    w, h = cols * scale + 2 * pad_x, 7 * scale + 2 * pad_y
    rows = [[False] * w for _ in range(h)]
    for n, ch in enumerate(text):
        for gy, line in enumerate(LOGO_GLYPHS[ch]):
            for gx, cell in enumerate(line):
                if cell == "X":
                    for dy in range(scale):
                        for dx in range(scale):
                            rows[pad_y + gy * scale + dy][pad_x + (n * 6 + gx) * scale + dx] = True
    return rows, w, h


def png(path, sized=False):
    """A flat PNG in a colour of its own (posters upright). A logo is a white wordmark on nothing; asked
    for with `?w=` ([sized]) it comes on black, as the server's smaller copies (JPEG) do."""
    w, h = (20, 30) if path.endswith("/poster") or "/cast/" in path else (40, 40) if path.endswith("/cover") else (48, 27)
    seed = zlib.crc32(path.encode())
    pixel = bytes(60 + (seed >> shift) % 120 for shift in (0, 8, 16)) + b"\xff"
    rows = [[pixel] * w for _ in range(h)]
    if "logo" in path:
        mask, w, h = logo_mask()
        rows = [[b"\xff\xff\xff\xff" if on else b"\0\0\0\xff" if sized else b"\0\0\0\0" for on in line] for line in mask]
    raw = b"".join(b"\0" + b"".join(row) for row in rows)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


def profile_photo():
    """Alex's photo: a smiling face on a sky gradient, nothing a letter avatar could be taken for."""
    n = 96
    rows = []
    for y in range(n):
        row = []
        for x in range(n):
            face = (x - 48) ** 2 + (y - 52) ** 2 <= 30 ** 2
            eye = (x - 37) ** 2 + (y - 44) ** 2 <= 16 or (x - 59) ** 2 + (y - 44) ** 2 <= 16
            mouth = 15 ** 2 <= (x - 48) ** 2 + (y - 52) ** 2 <= 18 ** 2 and y > 58
            row.append(b"\x30\x20\x20\xff" if face and (eye or mouth) else b"\xf4\xc8\x9a\xff" if face
                       else bytes((70 + y, 130 + y // 2, 220, 255)))
        rows.append(row)
    raw = b"".join(b"\0" + b"".join(row) for row in rows)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", n, n, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


# --- Music: one album of three generated tracks ---
ARTIST, ALBUM, TRACKS = 910, 900, [901, 902, 903]
ARTIST_NAME, ALBUM_TITLE, ALBUM_YEAR = "Northern Static", "Golden Hours", 2024
RATE, TRACK_SECONDS = 22050, 60
# Per track: title, step between arpeggio notes (s), arpeggio order, and four 4-second chords (MIDI notes).
SONGS = {
    901: ("Morning Light", 0.5, [0, 1, 2, 3, 2, 1, 3, 2],
          [[48, 55, 59, 64], [45, 52, 55, 60], [41, 48, 52, 57], [43, 50, 55, 59]]),
    902: ("Slow Tide", 0.4, [0, 2, 1, 3, 0, 2, 3, 1],
          [[45, 52, 55, 60], [41, 48, 52, 57], [48, 55, 59, 64], [40, 47, 50, 55]]),
    903: ("Paper Lanterns", 0.5, [0, 1, 2, 1, 3, 2, 1, 2],
          [[50, 57, 62, 66], [47, 54, 57, 62], [43, 50, 55, 59], [45, 52, 57, 61]]),
}
starred = set()
wavs, wav_lock = {}, threading.Lock()
music_options = {"lyrics": False, "long_titles": False}
LONG_TITLE = "Morning Light (Extended Orchestral Version with the Whole Choir and a Very Long Subtitle)"

# Lyrics (--lyrics) of the first two tracks. Made up here; the shape is what real LRC files have: the first line is empty
# (the intro), an instrumental break is an empty line or a note sign, two of them can follow each other.
SYNCED_LYRICS = [
    (0.0, ""), (3.0, "I walked down to the river"), (6.0, "Where the lanterns drift"), (9.0, "Nobody knows my name"),
    (12.0, "Do you hear the water?"), (15.0, "It has changed its course"), (18.0, "And so have I"), (21.0, "Under the morning light"),
    (24.0, "Carrying what I have"), (27.0, "One more verse to the shore"), (30.0, "And the shore is far"), (33.0, "Just wait for the tide to turn"),
    (36.0, "♪"), (39.0, ""), (42.0, "I know the river is patient now (patient now)"),
    (46.0, "Know the sea is waiting for someone who can stay (who can stay)"), (52.0, "La la la"), (56.0, ""),
]
PLAIN_LYRICS = ("Slow tide, slow tide\nCarry me home\n\nThe lamps are lit along the quay\nAnd nobody is alone\n\n\n"
                "Slow tide, slow tide\nWash the day away")


def cover(i):
    return f"/api/images/album/{i}/cover"


def album_card():
    return {"id": ALBUM, "kind": "album", "title": ALBUM_TITLE, "subtitle": ARTIST_NAME, "year": ALBUM_YEAR, "poster": cover(ALBUM)}


def artist_card():
    return {"id": ARTIST, "kind": "artist", "title": ARTIST_NAME, "poster": f"/api/images/artist/{ARTIST}/cover"}


def track(i):
    title = LONG_TITLE if i == TRACKS[0] and music_options["long_titles"] else SONGS[i][0]
    return {"id": i, "title": title, "artist": ARTIST_NAME, "artistId": ARTIST, "albumId": ALBUM, "album": ALBUM_TITLE,
            "discNo": 1, "trackNo": TRACKS.index(i) + 1, "durationMs": TRACK_SECONDS * 1000, "fileId": i + 8100,
            "lossless": True, "hasLyrics": music_options["lyrics"] and i != TRACKS[2], "cover": cover(ALBUM), "starred": i in starred, "cue": False}


def music_home():
    return {"shelves": [{"id": "recent-albums", "title": "Recently Added", "cards": [album_card()]},
                        {"id": "artists", "title": "Artists", "cards": [artist_card()]}]}


def music_page(items, query):
    """A `Page` of the server: the window [offset, offset+limit) of items and their total."""
    offset, limit = int(query.get("offset", ["0"])[0] or 0), int(query.get("limit", ["100"])[0] or 100)
    return {"items": items[offset:offset + limit], "total": len(items)}


def render_chord(notes, step, order, length=4.0, tail=0.8):
    """A chord's pad (two slightly detuned sines a note) with a plucked arpeggio over it, [length]+[tail] seconds long."""
    n, hz = int((length + tail) * RATE), lambda note: 440.0 * 2 ** ((note - 69) / 12) * 2 * math.pi / RATE
    buf = [0.0] * n
    for note in notes:
        w = hz(note)
        for detune in (1.0, 1.004):
            buf = [b + 0.06 * math.sin(w * detune * i) for i, b in enumerate(buf)]
    for k in range(int(length / step)):
        start, w = int(k * step * RATE), hz(notes[order[k % len(order)]] + 12)
        m = min(int(1.8 * RATE), n - start)
        tone = [(math.sin(w * i) + 0.25 * math.sin(2 * w * i)) * math.exp(-3.2 * i / RATE) * min(1.0, i / 80) * 0.22 for i in range(m)]
        buf[start:start + m] = [b + t for b, t in zip(buf[start:start + m], tone)]
    # Swell in over half a second; fade out over the tail, which the next chord's start overlaps.
    return [b * min(1.0, i / (0.5 * RATE)) * min(1.0, (n - i) / (tail * RATE)) for i, b in enumerate(buf)]


def wav(i):
    """The track's WAV (22050 Hz, mono, 16 bit, 60 s), rendered once."""
    with wav_lock:
        if i not in wavs:
            _, step, order, chords = SONGS[i]
            parts, total, length = [render_chord(c, step, order) for c in chords], TRACK_SECONDS * RATE, 4 * RATE
            mix = [0.0] * (total + 2 * length)
            for k in range(TRACK_SECONDS // 4):
                part, at = parts[k % len(parts)], k * length
                mix[at:at + len(part)] = [a + b for a, b in zip(mix[at:at + len(part)], part)]
            mix = mix[:total]
            peak = max(max(mix), -min(mix)) or 1.0
            # Peak at 85 %, a 20 ms fade-in and a 2 s fade-out.
            pcm = array("h", [int(v / peak * 0.85 * 32767 * min(1.0, n / (0.02 * RATE), (total - n) / (2 * RATE))) for n, v in enumerate(mix)])
            if sys.byteorder == "big":
                pcm.byteswap()
            data = pcm.tobytes()
            header = struct.pack("<4sI4s4sIHHIIHH4sI", b"RIFF", 36 + len(data), b"WAVE", b"fmt ", 16, 1, 1, RATE, RATE * 2, 2, 16, b"data", len(data))
            wavs[i] = header + data
        return wavs[i]


def music(path, query):
    """The answer (status, body) of a music route, or None when the path is not one."""
    missing = (404, {"error": "not found"})
    if path == "/api/music/albums":
        return 200, music_page([album_card()], query)
    if path == "/api/music/artists":
        return 200, music_page([artist_card()], query)
    if path == "/api/music/songs":
        return 200, music_page([track(i) for i in TRACKS], query)
    if path == "/api/music/shuffle":
        return 200, {"tracks": [track(i) for i in TRACKS]}
    if path == "/api/music/playlists":
        return 200, {"items": []}
    if path == "/api/music/plays":
        return 204, b""
    if match := re.fullmatch(r"/api/music/albums/(\d+)", path):
        if int(match[1]) != ALBUM:
            return missing
        return 200, {"card": album_card(), "artist": {"id": ARTIST, "name": ARTIST_NAME}, "year": ALBUM_YEAR, "genres": ["Ambient"],
                     "durationMs": TRACK_SECONDS * 1000 * len(TRACKS), "trackCount": len(TRACKS), "quality": "WAV 16-bit",
                     "tracks": [track(i) for i in TRACKS], "starred": ALBUM in starred}
    if match := re.fullmatch(r"/api/music/artists/(\d+)", path):
        if int(match[1]) != ARTIST:
            return missing
        return 200, {"card": artist_card(), "albums": [album_card()], "topTracks": [track(i) for i in TRACKS], "appearsOn": []}
    if match := re.fullmatch(r"/api/music/tracks/(\d+)(/lyrics)?", path):
        if int(match[1]) not in TRACKS:
            return missing
        if not match[2]:
            return 200, track(int(match[1]))
        if music_options["lyrics"] and int(match[1]) == TRACKS[0]:
            return 200, {"lyrics": "", "synced": True, "source": "lrc", "lines": [{"t": t, "text": text} for t, text in SYNCED_LYRICS]}
        if music_options["lyrics"] and int(match[1]) == TRACKS[1]:
            return 200, {"lyrics": PLAIN_LYRICS, "synced": False, "source": "lrc", "lines": []}
        return 200, {"lyrics": "", "synced": False, "source": "", "lines": []}
    return None


def entries(channel):
    """The channel's schedule entries (seq, item, file, start, end in ms) from the day before the run's to three days after."""
    at, end = int((DAY - timedelta(days=1)).timestamp() * 1000), int((DAY + timedelta(days=3)).timestamp() * 1000)
    lengths, out, seq = LENGTHS[(channel - 1) % len(LENGTHS)], [], 0
    # After a rebuild: the entries from `cut` on are other titles (and, but for channel 1, other lengths).
    cut, rebuilt = (rebuild["at"] + 60 * MIN if rebuild["at"] is not None else None), False
    while at < end:
        # Channel 1: a film is two files, back to back; it is cut between two films.
        rebuilt = rebuilt or (cut is not None and at >= cut and (channel != 1 or seq % 2 == 0))
        length = lengths[(seq + rebuilt) % len(lengths)] * MIN
        film, part = (seq // 2, seq % 2) if channel == 1 else (seq, 0)
        film += 500 * rebuilt
        out.append({"seq": seq, "item": channel * 1000 + film, "file": channel * 100000 + film * 10 + part, "start": at, "end": at + length})
        at, seq = at + length, seq + 1
    return out


def iso(ms):
    return datetime.fromtimestamp(ms / 1000, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def programs(channel, from_ms, to_ms):
    """`Store.Range` + `channelsAPI.programs` of the server: the entries overlapping [from, to), a film's parts joined."""
    es = [e for e in entries(channel) if e["end"] > from_ms and e["start"] < to_ms]
    out, i = [], 0
    while i < len(es):
        e, end = es[i], es[i]["end"]
        while i + 1 < len(es) and es[i + 1]["item"] == e["item"] and es[i + 1]["file"] != e["file"] and es[i + 1]["start"] == end:
            i += 1
            end = es[i]["end"]
        i += 1
        out.append({"id": f"{channel}-{e['seq']}", "itemId": e["item"], "kind": "movie", "title": f"Programme {e['item'] % 1000 + 1} of channel {channel}",
                    "overview": "A test programme.", "year": 2020, "start": iso(e["start"]), "end": iso(end),
                    "poster": f"/api/images/local/{e['item']}/poster", "backdrop": f"/api/images/local/{e['item']}/backdrop"})
    return out


def category_ids(number, category):
    """The ids of a channel's categories as the server sends them (`categories`): AI topics, a source, its group."""
    ids = []
    if big["categories"]:
        # A big playlist: one or two AI topics, and one of two sources (first and second half of the numbers).
        ids.append("ai:" + AI_TOPICS[number % len(AI_TOPICS)][0])
        if number % 4 == 0:
            ids.append("ai:" + AI_TOPICS[(number + 1) % len(AI_TOPICS)][0])
        ids.append("source:1" if number <= big["channels"] // 2 else "source:2")
    if category:
        ids.append("group:" + category)
    return ids


def channel(number):
    # Channels 2 and 5 have an uploaded logo (transparent), as the server names it.
    logo = {"logoUrl": f"/api/channels/{number}/logo.png?v=1"} if number in (2, 5) else {}
    names = big["categories"]
    if names:
        # A tenth of the channels has no group, as in playlists that do not set one.
        category = "" if number % 10 == 0 else names[(number - 1) * len(names) // big["channels"]]
    else:
        category = "Films" if number % 2 else "Series"
    # Without --old-categories the server's `categories` (left out for a channel in none, as the server does).
    ids = [] if big["legacy"] else category_ids(number, category)
    return {"id": number, "number": number, "name": f"Channel {number}", "category": category, "favorite": number in favorites,
            **({"categories": ids} if ids else {}), **logo}


def category_list():
    """The top-level `categories` of `GET /api/channels`: every category once, topics by count, sources, groups by count then name."""
    counts, names, kinds = {}, {}, {}
    for number in range(1, big["channels"] + 1):
        for cid in channel(number).get("categories", []):
            counts[cid] = counts.get(cid, 0) + 1
            kind, _, key = cid.partition(":")
            kinds[cid] = kind
            names[cid] = dict(AI_TOPICS)[key] if kind == "ai" else "Playlist " + "AB"[int(key) - 1] if kind == "source" else key
    rank = {"ai": 0, "source": 1, "group": 2}
    ids = sorted(counts, key=lambda c: (rank[kinds[c]], (-counts[c], names[c]) if kinds[c] != "source" else (0, c)))
    return [{"id": c, "name": names[c], "kind": kinds[c], "count": counts[c]} for c in ids]


def channels(now_ms):
    out = []
    for number in range(1, big["channels"] + 1):
        on_air = programs(number, now_ms, now_ms + 6 * 60 * MIN)
        out.append({**channel(number), "personal": False, "auto": True, "enabled": True, "now": on_air[0], "next": on_air[1]})
    return {"channels": out, "lastChannel": last_channel[0], **({} if big["legacy"] else {"categories": category_list()})}


def epg(query, now_ms):
    """`GET /api/channels/epg?from=&hours=`, clamped as the server clamps it."""
    from_ms = (now_ms - 60 * MIN) // (30 * MIN) * (30 * MIN)
    if "from" in query:
        from_ms = int(datetime.fromisoformat(query["from"][0].replace("Z", "+00:00")).timestamp() * 1000)
    from_ms = min(max(from_ms, now_ms - 12 * 60 * MIN), now_ms + 47 * 60 * MIN)
    hours = min(int(query.get("hours", ["0"])[0] or 0) or 6, 24)
    to_ms = from_ms + hours * 60 * MIN
    rows = [{**channel(n), "programs": programs(n, from_ms, to_ms)} for n in range(1, big["channels"] + 1)]
    if rebuild["pages_left"]:
        rebuild["pages_left"] -= 1
        if not rebuild["pages_left"]:
            rebuild["at"] = now_ms
            print(f"schedule rebuilt from {iso(now_ms + 60 * MIN)} on", flush=True)
    return {"from": iso(from_ms), "to": iso(to_ms), "channels": rows}


def card_state(ref):
    """The `state` of the card [ref]: its run's progress, else what its sample card says."""
    if ref in cards["runs"]:
        since = cards["runs"][ref]
        if since is None:
            return {"active": False}
        fraction = (datetime.now(timezone.utc).timestamp() - since) / CARD_RUN_SECONDS
        if fraction >= 1:
            return {"active": False, "libraryItemId": MOVIE}
        return {"active": True, "fraction": fraction, "text": f"Downloading {int(fraction * 100)}%", "cancel": True}
    sample = json.loads(CARDS_SAMPLE.read_text())["cards"]
    return next((c["state"] for c in sample if isinstance(c, dict) and c.get("ref") == ref and "state" in c), None)


def card_answer(path, query, body):
    """The search cards of --cards: (status, body), or None for what the addon answers as without them."""
    app = "/api/addons/alpha/x/app"
    if path == f"{app}/search" and query.get("q", [""])[0].startswith("http"):
        return 200, json.loads(CARDS_SAMPLE.read_text())
    if path == f"{app}/state" and "ref" in query:
        state = card_state(query["ref"][0])
        return 200, {"ways": {} if state is None else {"fetch": state}}
    if body.get("way") != "fetch":
        return None
    ref = str(body.get("ref", ""))
    if path == f"{app}/step":
        return 200, {"title": "Quality", "rows": [
            {"ref": f"{ref}:1080", "label": "1080p", "detail": "about 450 MB", "current": True, "final": True},
            {"ref": f"{ref}:720", "label": "720p", "final": True}]}
    if path == f"{app}/run":
        cards["runs"][ref.rsplit(":", 1)[0]] = datetime.now(timezone.utc).timestamp()
        return 200, {"done": "Download started"}
    if path == f"{app}/cancel":
        cards["runs"][ref] = None
        return 200, {"done": "Cancelled"}
    return None


def words(en, ru):
    return ru if ui_language[0] == "ru" else en


def offers_answer():
    """Four rows as the server ranks them, best first."""
    def offer(ref, resolution, voice, label, **extra):
        return {"addonId": "alpha", "label": label, "way": "watch", "ref": ref, "class": resolution, "plays": "yes", "start": "now", "voice": voice, **extra}
    studio = words("Professional multi-voice", "Профессиональный многоголосый")
    dubbed = words("Dubbed", "Дубляж")
    rows = [offer("o-1", 2160, studio if addon["long"] else dubbed, words("Provider", "Провайдер"), hdr=True),
            offer("o-2", 2160, dubbed if addon["long"] else studio, words("Archive", "Архив"), start="prepare"),
            offer("o-3", 1080, dubbed, words("Online", "Онлайн")),
            offer("o-4", 1080, words("Original", "Оригинал"), words("Archive", "Архив"), original=True)]
    return {"offers": rows, "more": False}


SHELF = [("North Wind", "Северный ветер"), ("The Paper Lighthouse", "Бумажный маяк"), ("The Brass Compass", "Латунный компас"),
         ("North Wind and the Secret of the Lost Archipelago", "Северный ветер и тайна затерянного архипелага"),
         ("The Glass Pass", "Стеклянный перевал"), ("The Copper Island", "Медный остров"), ("Amber Valley", "Янтарная долина"),
         ("The Autumn Ferry", "Осенний паром")]


def catalog_answer(path, query, body):
    """`x/app/catalog` of --catalog."""
    app = "/api/addons/alpha/x/app/catalog"
    # The «sorts» may be sections, as here: the app's menu over them is «Show».
    sections = [("films", "Films", "Фильмы"), ("cartoons", "Cartoons", "Мультфильмы"), ("3d", "3D", "3D"), ("turkey", "Series from Turkey", "Сериалы Турции"),
                ("holidays", "Happy holidays!", "С наступающим!"), ("new", "New releases", "Новинки")]
    if path == app:
        genres = [("sf", "Science fiction", "Научная фантастика"), ("documentary", "Documentary", "Документальные"), ("crime", "Crime", "Криминальные"),
                  ("drama", "Drama", "Драма"), ("comedy", "Comedy", "Комедия"), ("adventure", "Adventure", "Приключения"), ("detective", "Detective", "Детектив")]
        genres += [(f"g{n}", f"Genre {n}", f"Жанр {n}") for n in range(8, 28)]
        listed = [{"id": i, "label": words(en, ru)} for i, en, ru in sections]
        return 200, {"genres": [{"id": i, "label": words(en, ru)} for i, en, ru in genres], "sorts": listed, "genreSorts": listed[:2]}
    if path == f"{app}/items":
        cursor = query.get("cursor", [None])[0]
        page = 1 if cursor is None else int(cursor[1:])
        # «Documentary» is a narrow genre: one title in every third page, each page a while on its way.
        if query.get("genre", [None])[0] == "documentary":
            time.sleep(0.4)
            items = [{"ref": f"d-{page}", "title": words(*SHELF[page % len(SHELF)]), "year": 2025, "badges": ["1080p"]}] if page % 3 == 0 else []
            return 200, {"items": items, **({"cursor": f"p{page + 1}"} if page < 60 else {})}
        if page == 2:
            return 200, {"items": [], "cursor": "p3"}
        first = (page - 1 - (page > 2)) * 30
        items = [{"ref": f"t-{n + 1}", "title": words(*SHELF[n % len(SHELF)]), "year": 2026 - n % 3, "poster": f"/api/images/local/shelf{n + 1}/poster",
                  "badges": ["1080p" if n % 3 == 2 else "4K"]} for n in range(first, first + 30)]
        return 200, {"items": items, **({"cursor": f"p{page + 1}"} if page < 4 else {})}
    if path == f"{app}/open":
        return 200, {"way": "watch", "ref": "cat-ref"} if body.get("ref") == "t-2" else {"tmdbId": OUTSIDE_TMDB}
    return None


def addon_answer(command, path, query, body):
    """`x/app` of the addon "alpha", `GET /api/title` and the input player: (status, body) or None for another path."""
    if path == "/api/addons/web":
        return 200, [{"id": "alpha", "entry": "/api/addons/alpha/web/index.js"}]
    if cards["on"] and (reply := card_answer(path, query, body)) is not None:
        return reply
    if addon["catalog"] and (reply := catalog_answer(path, query, body)) is not None:
        return reply
    if addon["offers"] and command == "POST" and re.fullmatch(r"/api/title/(movie|series)/\d+/offers", path):
        return 200, offers_answer()
    if path == "/api/addons/alpha/x/app":
        return 200, {"v": 1, "ways": [
            {"id": "watch", "label": "Watch from a source", "icon": "globe", "role": "watch", "kinds": ["movie", "series"], "scope": "any", "episodes": True},
            {"id": "keep", "label": "Keep on the server", "icon": "download", "role": "keep", "kinds": ["movie", "series"], "scope": "outside", "episodes": False}],
            "search": {"label": "From a link" if cards["on"] else "Find and watch"},
            **({"catalog": {"label": words("Provider", "Провайдер"), "kinds": ["movie", "series"]}} if addon["catalog"] else {})}
    if path == "/api/addons/alpha/x/app/search":
        return 200, {"titles": [
            {"kind": "movie", "tmdbId": MOVIE_TMDB, "title": "Movie 1", "year": 2019, "poster": f"/api/images/local/{MOVIE}/poster", "inLibrary": True, "libraryItemId": MOVIE},
            {"kind": "movie", "tmdbId": OUTSIDE_TMDB, "title": "Far Away Film", "year": 2020, "poster": "/api/images/local/outside/poster", "inLibrary": False}]}
    if path == "/api/addons/alpha/x/app/step":
        ref = body.get("ref")
        if ref is None:
            return 200, {"title": "Source", "note": "Pick a source", "rows": [
                {"ref": "src-1", "label": "Source One", "detail": "Fast", "badges": ["HD", "Audio RU EN", "Subtitles"], "current": True, "final": False},
                {"ref": "src-2", "label": "Source Two", "final": False}]}
        return 200, {"title": "Quality", "rows": [
            {"ref": "q-1080", "label": "1080p", "detail": "12.3 GB", "badges": ["4K"], "final": True},
            {"ref": "q-720", "label": "720p", "final": True}]}
    if path == "/api/addons/alpha/x/app/run":
        if body.get("way") == "keep":
            addon["keep"]["since"] = datetime.now(timezone.utc).timestamp()
            return 200, {"done": "Started"}
        if body.get("quick") and not addon["remembered"]:
            return 200, {"pick": True}
        addon["remembered"] = True
        return 200, {"input": "in-1"}
    if path == "/api/addons/alpha/x/app/state":
        since = addon["keep"]["since"]
        if since is None:
            return 200, {"ways": {}}
        fraction = min((datetime.now(timezone.utc).timestamp() - since) / 60, 1)
        if fraction >= 1:
            return 200, {"ways": {"keep": {"active": False}}}
        return 200, {"ways": {"keep": {"active": True, "fraction": fraction, "text": f"Saved {int(fraction * 100)}%", "cancel": True}}}
    if path == "/api/addons/alpha/x/app/cancel":
        addon["keep"]["since"] = None
        return 200, {"done": "Cancelled"}
    if match := re.fullmatch(r"/api/title/(movie|series)/(\d+)", path):
        tmdb = int(match[2])
        in_library = tmdb == MOVIE_TMDB
        if addon["offers"] and ui_language[0] == "ru" and not in_library:
            return 200, {"tmdbId": tmdb, "extId": "", "kind": match[1], "title": SHELF[3][1], "year": 2024, "inLibrary": False,
                         "poster": "/api/images/local/outside/poster", "backdrop": "/api/images/local/outside/backdrop",
                         "overview": "Смотритель маяка находит в судовом журнале карту островов, которых нет ни на одном плане. "
                                     "Чтобы успеть до первых льдов, ей придётся довериться ветру.",
                         "genres": ["приключения", "детектив"], "runtime": 134, "cast": [],
                         "seasons": [{"number": 1, "episodes": 3}] if match[1] == "series" else []}
        return 200, {"tmdbId": tmdb, "extId": "", "kind": match[1], "title": "Far Away " + ("Film" if match[1] == "movie" else "Show"), "year": 2020,
                     "poster": "/api/images/local/outside/poster", "overview": "A title the library does not have.", "inLibrary": in_library,
                     "libraryItemId": MOVIE if in_library else None, "backdrop": "/api/images/local/outside/backdrop",
                     "genres": ["Drama"], "runtime": 95, "cast": [], "seasons": [{"number": 1, "episodes": 3}]}
    if path == "/api/play/input/in-1" and command == "GET":
        return 200, {"id": "in-1", "addonId": "alpha", "name": "Movie.mkv", "itemId": 0, "slow": False, "startSec": 0}
    if path == "/api/play/input/in-1" and command == "POST":
        return 200, {"mode": "direct", "url": "/api/play/input/in-1/direct", "startSec": 0, "durationMs": 30000, "audio": [], "audioIndex": -1,
                     "subtitles": [], "quality": {"selected": "auto", "applied": "auto"}}
    if path == "/api/play/input/in-1/progress":
        return 204, b""
    if path == "/api/play/input/in-1/direct":
        return 200, CLIP.read_bytes()
    if path == "/api/auth/media-key":
        return 200, {"key": "fake-media-key", "expiresAt": "2099-01-01T00:00:00Z"}
    if path == "/api/search":
        return 200, {"library": [movie_card(MOVIE)], "albums": [], "artists": [], "songs": []}
    return None


def request_json(r, admin=False):
    video = r["kind"] in ("movie", "series")
    return {"id": r["id"], "key": r["key"], "kind": r["kind"], "tmdbId": r.get("tmdbId", 0), "extId": r.get("extId", ""), "title": r["title"],
            "subtitle": r.get("subtitle", ""), "year": 2020, "poster": "/api/images/local/outside/poster" if video else "", "aliases": [],
            "rating": "6+" if video else "", "status": r["status"], "reason": r.get("reason", ""), "libraryItemId": None,
            "createdAt": r["createdAt"], **({"user": {"id": 2, "name": "Sam", "avatar": "grad-5"}} if admin else {})}


def sample_requests():
    now = datetime.now(timezone.utc)
    for i, (kind, tmdb, title, status, reason, ago) in enumerate([
            ("movie", 9001, "Far Away Film", "pending", "", 12),
            ("series", 9002, "Far Away Show", "approved", "", 300),
            ("movie", 9003, "Another Far Film", "declined", "Too scary for now", 1500)], start=1):
        requests_state["items"][f"{kind}|tmdb:{tmdb}"] = {
            "id": i, "kind": kind, "key": f"tmdb:{tmdb}", "tmdbId": tmdb, "title": title, "status": status, "reason": reason,
            "createdAt": (now - timedelta(minutes=ago)).strftime("%Y-%m-%dT%H:%M:%SZ")}


def candidate_json(kind, tmdb, title, subtitle="", ext_id=""):
    key = f"tmdb:{tmdb}" if kind in ("movie", "series") else f"ext:{ext_id}"
    made = requests_state["items"].get(f"{kind}|{key}")
    return {"kind": kind, "tmdbId": tmdb, "extId": ext_id, "title": title, "subtitle": subtitle, "year": 2020,
            "poster": "/api/images/local/outside/poster" if kind in ("movie", "series") else "", "explicit": False, "aliases": [],
            "kidRequest": {"key": key, "allowed": True, "request": request_json(made) if made else None}}


def kid_requests_answer(command, path, query, body, kid):
    """The `/api/requests/*` endpoints and the kid's title page (`GET /api/title`): (status, body) or None for another path."""
    if path.startswith("/api/title/") and kid:
        match = re.fullmatch(r"/api/title/(movie|series)/(\d+)", path)
        if not match:
            return None
        tmdb, blocked = int(match[2]), int(match[2]) == BLOCKED_TMDB
        made = requests_state["items"].get(f"{match[1]}|tmdb:{tmdb}")
        return 200, {"tmdbId": tmdb, "extId": "", "kind": match[1], "title": CATALOGUE.get(tmdb, "Far Away " + ("Film" if match[1] == "movie" else "Show")), "year": 2020,
                     "poster": "/api/images/local/outside/poster", "overview": "A title the library does not have.", "inLibrary": False,
                     "libraryItemId": None, "backdrop": "/api/images/local/outside/backdrop", "genres": ["Drama"], "runtime": 95, "cast": [],
                     "seasons": [{"number": 1, "episodes": 3}] if match[1] == "series" else [],
                     "kidRequest": {"key": f"tmdb:{tmdb}", "allowed": not blocked, "blocked": "This is 16+, and this profile allows up to 6+" if blocked else None,
                                    "request": request_json(made) if made else None}}
    if not path.startswith("/api/requests"):
        return None
    items = requests_state["items"]
    if path == "/api/requests/search" and command == "GET":
        if not kid:
            return 403, {"error": "Only kid profiles can ask"}
        kind = query.get("kind", [""])[0]
        if kind == "video":
            return 200, [candidate_json("movie", 9001, "Far Away Film"), candidate_json("series", OUTSIDE_SERIES_TMDB, "Far Away Show"),
                         candidate_json("movie", 9003, "Another Far Film"), candidate_json("movie", BLOCKED_TMDB, "Grown-up Film"),
                         candidate_json("movie", 9004, "Brand New Film")]
        if kind == "music":
            return 200, [candidate_json("music", 0, "Test Album", "Test Artist", "mb-1")]
        return 200, []
    if path == "/api/requests/mine" and command == "GET":
        return 200, [request_json(r) for r in sorted(items.values(), key=lambda r: -r["id"])]
    if path == "/api/requests" and command == "POST":
        if not kid:
            return 403, {"error": "Only kid profiles can ask"}
        kind, tmdb = body.get("kind", ""), int(body.get("tmdbId") or 0)
        if tmdb == BLOCKED_TMDB:
            return 403, {"error": "This is 16+, and this profile allows up to 6+", "code": "rating"}
        key = f"tmdb:{tmdb}" if kind in ("movie", "series") else f"ext:{body.get('extId', '')}"
        if f"{kind}|{key}" not in items:
            items[f"{kind}|{key}"] = {"id": requests_state["next"], "kind": kind, "key": key, "tmdbId": tmdb, "extId": body.get("extId", ""),
                                      "title": body.get("title", ""), "subtitle": body.get("subtitle", ""), "status": "pending",
                                      "createdAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")}
            requests_state["next"] += 1
        return 200, request_json(items[f"{kind}|{key}"])
    if kid:
        return 403, {"error": "Only an administrator can do this"}
    if path == "/api/requests" and command == "GET":
        return 200, [request_json(r, admin=True) for r in sorted(items.values(), key=lambda r: (r["status"] != "pending", -r["id"]))]
    if path == "/api/requests/count":
        return 200, {"pending": sum(r["status"] == "pending" for r in items.values())}
    if match := re.fullmatch(r"/api/requests/(\d+)/(approve|decline)", path):
        found = next((r for r in items.values() if r["id"] == int(match[1])), None)
        if found is None:
            return 404, {"error": "Request not found"}
        if found["status"] != "pending":
            return 409, {"error": "Already answered"}
        found["status"] = "approved" if match[2] == "approve" else "declined"
        found["reason"] = str(body.get("reason", "")) if match[2] == "decline" else ""
        return 200, request_json(found, admin=True)
    return None


IMAGE_CACHE = [("Cache-Control", "private, max-age=604800")]


# --books: the two books and the places saved in them (item id -> {locator, fraction}).
books_state = {"on": False, "progress": {}}
EPUB_BOOK, FB2_BOOK = 900, 901
SENTENCES = {
    "en": ["The keeper climbed the iron stairs before the light failed.", "Below him the sea turned from slate to ink.",
           "He trimmed the wick and wiped the glass with an old linen cloth.", "Far out a small boat showed a single yellow lamp.",
           "Nobody had warned him how loud the silence could be at night.", "In the logbook he wrote the hour, the wind and the tide.",
           "By morning the gulls were arguing over the weed on the rocks."],
    "ru": ["Смотритель поднялся по железной лестнице, пока не стемнело.", "Внизу море из серого становилось чернильным.",
           "Он поправил фитиль и протёр стекло старой льняной тряпкой.", "Далеко в море маленькая лодка зажгла жёлтый фонарь.",
           "Никто не предупредил его, какой громкой бывает ночная тишина.", "В журнал он записал час, ветер и прилив.",
           "К утру чайки уже спорили из-за водорослей на камнях."],
}
CHAPTERS = {"en": ["The Lamp", "The Storm", "The Letter"], "ru": ["Фонарь", "Шторм", "Письмо"]}
# What a hostile book could try; none of it may do anything.
HOSTILE = (
    '<script>document.body.textContent="SCRIPT RAN";parent.webkit.messageHandlers.vault.postMessage({type:"error",message:"script"})</script>'
    '<img src="x-missing.png" alt="" onerror="document.body.textContent=\'SCRIPT RAN\'"/>'
    '<img src="https://example.com/tracking-pixel.png" alt=""/>'
    '<p><a href="https://example.com/about">A link out of the book</a></p>'
)


def paragraphs(lang, chapter, count=24):
    lines = SENTENCES[lang]
    return "".join("<p>" + " ".join(lines[(chapter * 3 + p * 2 + i) % len(lines)] for i in range(3 + p % 3)) + "</p>" for p in range(count))


def epub():
    xhtml = ('<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">'
             "<head><title>{title}</title></head><body>{body}</body></html>")
    names = [f"chapter{n}.xhtml" for n in range(1, len(CHAPTERS["en"]) + 1)]
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("mimetype", "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml", '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
                   '<rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
        items = "".join(f'<item id="c{n}" href="{name}" media-type="application/xhtml+xml" properties="scripted"/>' for n, name in enumerate(names))
        refs = "".join(f'<itemref idref="c{n}"/>' for n in range(len(names)))
        z.writestr("book.opf", '<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">'
                   '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:fake:900</dc:identifier>'
                   "<dc:title>The Lighthouse Keeper</dc:title><dc:language>en</dc:language></metadata>"
                   f'<manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>{items}</manifest>'
                   f"<spine>{refs}</spine></package>")
        links = "".join(f'<li><a href="{name}">{title}</a></li>' for name, title in zip(names, CHAPTERS["en"]))
        z.writestr("nav.xhtml", xhtml.format(title="Contents", body=f'<nav epub:type="toc"><ol>{links}</ol></nav>'))
        for n, (name, title) in enumerate(zip(names, CHAPTERS["en"])):
            z.writestr(name, xhtml.format(title=title, body=f"<h1>{title}</h1>{HOSTILE if n == 0 else ''}{paragraphs('en', n)}"))
    return out.getvalue()


def fb2():
    sections = "".join(f"<section><title><p>{title}</p></title>{paragraphs('ru', n)}</section>" for n, title in enumerate(CHAPTERS["ru"]))
    return ('<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" '
            'xmlns:l="http://www.w3.org/1999/xlink"><description><title-info><book-title>Маяк на острове</book-title>'
            "<lang>ru</lang></title-info></description><body>" + sections + "</body></FictionBook>").encode()


BOOKS = {EPUB_BOOK: ("The Lighthouse Keeper", "Nora Vale", 9001, "EPUB", epub), FB2_BOOK: ("Маяк на острове", "Нора Вейл", 9011, "FB2", fb2)}


def book_card(i):
    title, author, *_ = BOOKS[i]
    fraction = books_state["progress"].get(i, {}).get("fraction", 0)
    return {"id": i, "kind": "book", "title": title, "subtitle": author, "poster": "", "progress": fraction}


def books_answer(handler, command, path, body):
    """The --books routes: (status, body, content type) or None."""
    if path == "/api/books/home":
        return 200, {"shelves": [{"id": "recent", "title": "Recently Added", "cards": [book_card(i) for i in BOOKS]}]}, "application/json"
    if path == "/api/books":
        return 200, {"items": [book_card(i) for i in BOOKS], "total": len(BOOKS)}, "application/json"
    if (match := re.fullmatch(r"/api/books/(\d+)", path)) and int(match[1]) in BOOKS:
        i = int(match[1])
        _, author, file_id, kind, make = BOOKS[i]
        saved = books_state["progress"].get(i)
        return 200, {"card": book_card(i), "kind": "book", "authors": [author], "readFileId": file_id,
                     "files": [{"id": file_id, "format": kind, "size": len(make())}], "want": False,
                     "progress": {**saved, "finished": False} if saved else None}, "application/json"
    if match := re.fullmatch(r"/api/stream/(\d+)", path):
        if handler.headers.get("Authorization") != "Bearer test-device-token" or "?" in handler.path:
            print(f"books: REFUSED {handler.path}", flush=True)
            return 401, {"error": "unauthorized"}, "application/json"
        for _, _, file_id, _, make in BOOKS.values():
            if file_id == int(match[1]):
                print(f"books: file {file_id} sent", flush=True)
                return 200, make(), "application/octet-stream"
    if command == "GET" and (match := re.fullmatch(r"/api/progress/(\d+)", path)) and int(match[1]) in BOOKS:
        saved = books_state["progress"].get(int(match[1]))
        return 200, {"positionMs": 0, "durationMs": 0, "finished": False, "locator": "", "fraction": 0, "updatedAt": None, **(saved or {})}, "application/json"
    if command == "PUT" and (match := re.fullmatch(r"/api/progress/(\d+)", path)) and int(match[1]) in BOOKS:
        books_state["progress"][int(match[1])] = {"locator": body.get("locator", ""), "fraction": body.get("fraction", 0),
                                                  "updatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"}
        print(f"books: progress {match[1]} {json.dumps(body)}", flush=True)
        return 204, b"", "application/json"
    return None


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    embed_key = "aqz-KE-bpKQ"
    movies = 23

    def send(self, status, body, content_type="application/json", headers=()):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)

    def send_track(self, track_id):
        """The track's WAV with Range support (`bytes=a-b`, `a-`, `-n`), as the player seeks."""
        data = wav(track_id)
        size, headers, status, start, end = len(data), [("Accept-Ranges", "bytes")], 200, 0, len(data) - 1
        asked = re.fullmatch(r"bytes=(\d*)-(\d*)", (self.headers.get("Range") or "").strip())
        if asked and (asked[1] or asked[2]):
            start = int(asked[1]) if asked[1] else max(size - int(asked[2]), 0)
            end = min(int(asked[2]), size - 1) if asked[1] and asked[2] else size - 1
            if start >= size:
                return self.send(416, b"", "audio/wav", [("Content-Range", f"bytes */{size}")])
            if start <= end:
                status = 206
                headers.append(("Content-Range", f"bytes {start}-{end}/{size}"))
            else:
                start, end = 0, size - 1
        try:
            self.send(status, data[start:end + 1], "audio/wav", headers)
        except (BrokenPipeError, ConnectionResetError):
            self.close_connection = True

    def answer(self):
        url = urlparse(self.path)
        path, query = url.path, parse_qs(url.query)
        now_ms = int(datetime.now(timezone.utc).timestamp() * 1000)
        raw = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        body = json.loads(raw) if raw.strip() else {}
        kid = ME["isKid"]
        if books_state["on"] and (reply := books_answer(self, self.command, path, body)) is not None:
            return self.send(*reply)
        if requests_state["on"] and (reply := kid_requests_answer(self.command, path, query, body, kid)) is not None:
            return self.send(*reply)
        if addon["on"] and not kid and (reply := addon_answer(self.command, path, query, body)) is not None:
            status, answer = reply
            return self.send(status, answer, "video/mp4" if isinstance(answer, bytes) and status == 200 else "application/json")
        if path == "/api/me/devices/current/history" and self.command == "PUT":
            return self.send(403, {"error": "Only an administrator can change this"}) if kid else self.send(*switch_history(body))
        if path == "/api/me/managed" and self.command == "POST":
            if kid:
                return self.send(403, {"error": "Only an administrator can change this"})
            name = str(body.get("name", "")).strip()
            if not name:
                return self.send(400, {"error": "Enter a name"})
            return self.send(201, {**new_account(name), "devices": []})
        if path == "/api/me/managed":
            return self.send(200, managed_list())
        if path == "/api/me/devices":
            return self.send(200, {"items": [{"id": 1, "kind": "native", "name": "Android TV", "model": "Emulator", "version": "1.0",
                                              "createdAt": "2026-11-01T10:00:00Z", "lastSeen": "2026-11-19T10:00:00Z", "current": True,
                                              "userId": ME["id"], "userName": ME["name"], "userAvatar": ME["avatar"], "history": history_ref()}]})
        # Artwork is cached for a week, as the server sends it (the apps' image loader honours it).
        if path == "/api/profiles/1/photo":
            return self.send(200, profile_photo(), "image/png", headers=IMAGE_CACHE)
        if path.startswith("/api/images/") or path.endswith("/logo.png"):
            return self.send(200, png(path, sized="w" in query), "image/png", headers=IMAGE_CACHE)
        if path.endswith(".mp4"):
            return self.send(200, CLIP.read_bytes(), "video/mp4")
        if re.fullmatch(r"/api/trailers/movieTrailer1/play", path):
            return self.send(200, {"url": "/api/trailers/movieTrailer1.mp4?mk=test-mk", "durationMs": 30000})
        if match := re.fullmatch(r"/api/tracks/(\d+)/stream", path):
            return self.send_track(int(match[1])) if int(match[1]) in TRACKS else self.send(404, {"error": "not found"})
        if match := re.fullmatch(r"/api/music/star/(\d+)", path):
            (starred.add if self.command == "POST" else starred.discard)(int(match[1]))
            return self.send(204, b"")
        if (reply := music(path, query)) is not None:
            return self.send(*reply)
        if match := re.fullmatch(r"/api/channels/(\d+)/favorite", path):
            (favorites.add if self.command == "PUT" else favorites.discard)(int(match[1]))
            return self.send(204, b"")
        if path in ("/api/channels/last", "/api/channels/opened"):
            return self.send(204, b"")
        # --live-hls: every channel plays that HLS directory (its media key is any key).
        if path == "/api/auth/media-key" and live_hls[0]:
            return self.send(200, {"key": "fake-media-key", "expiresAt": "2099-01-01T00:00:00Z"})
        if (match := re.fullmatch(r"/api/channels/live/\d+/([\w.-]+)", path)) and live_hls[0]:
            file = live_hls[0] / match[1]
            if not file.is_file():
                return self.send(404, {"error": "not found"})
            kind = "application/vnd.apple.mpegurl" if file.suffix == ".m3u8" else "video/mp2t"
            return self.send(200, file.read_bytes(), kind)
        if match := re.fullmatch(r"/api/items/(\d+)/trailers", path):
            return self.send(200, trailers(int(match[1]), self.embed_key))
        if family_state["on"] and (match := re.fullmatch(r"/api/items/(\d+)/family", path)):
            return self.send(200, family_json(int(match[1]), kid))
        if family_state["on"] and self.command == "POST" and (match := re.fullmatch(r"/api/progress/(\d+)/adopt", path)):
            return self.send(*adopt_answer(int(match[1]), body, kid))
        if match := re.fullmatch(r"/api/items/(\d+)", path):
            return self.send(200, item(int(match[1])))
        if path == "/api/items":
            series = query.get("kind") == ["series"]
            cards = [series_card()] + [series_card(SERIES + 100 + i, f"Show {i + 1}") for i in range(1, 30)] if series else [movie_card(MOVIE + i, **({"badges": ["4K", "Audio RU EN"]} if i % 3 else {})) for i in range(Handler.movies)]
            return self.send(200, {"items": cards, "total": len(cards)})
        answers = {
            "/api/health": {"ok": True, "serverId": SERVER_ID, "version": "1.5.0"},
            "/api/setup": {"needsSetup": False},
            "/api/profiles": PROFILES,
            "/api/auth/token": {"token": "test-device-token", "user": {**ME, **({"canRequest": kid, "requests": not kid} if requests_state["on"] else {})}},
            "/api/me": {**ME, "deviceHistory": history_ref(), **({"canRequest": kid, "requests": not kid} if requests_state["on"] else {})},
            "/api/me/ui-language": {"language": ui_language[0], "effective": ui_language[0] or "en"},
            "/api/me/playback-prefs": {"audioLangs": [], "subMode": "off", "subLangs": []},
            "/api/search": {"library": [movie_card(MOVIE)], "albums": [], "artists": [], "songs": []},
            "/api/home": home(),
            "/api/music/home": music_home(),
            "/api/books/home": {"shelves": []},
            "/api/music/genres": {"genres": []},
        }
        if path in answers:
            return self.send(200, answers[path])
        if path == "/api/channels":
            return self.send(200, channels(now_ms))
        if path == "/api/channels/epg":
            return self.send(200, epg(query, now_ms))
        if path.startswith("/api/progress/") and self.command == "GET":
            return self.send(200, progress_json(int(path.rsplit("/", 1)[1]) if path.rsplit("/", 1)[1].isdigit() else 0))
        self.send(404, {"error": "not found"})

    do_GET = do_POST = do_PUT = do_DELETE = do_HEAD = answer


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    args.add_argument("--port", type=int, default=8421)
    args.add_argument("--host", default="127.0.0.1", help="0.0.0.0 to let a device on the network in")
    args.add_argument("--trailer", default=Handler.embed_key, help="the YouTube video the embedded trailer plays")
    args.add_argument("--rebuild-after", type=int, metavar="PAGES", help="rebuild the schedule once, after this many guide pages were answered")
    args.add_argument("--channels", type=int, metavar="N", help="serve N channels (default 8), to try a big playlist")
    args.add_argument("--movies", type=int, default=Handler.movies, metavar="N", help="the Movies grid has N films (default 23), to try a long one")
    args.add_argument("--categories", type=int, metavar="M", help="spread the channels over M categories (named like a playlist's groups)")
    args.add_argument("--old-categories", action="store_true", help="answer as a server without `categories` (the apps use each channel's `category` text)")
    args.add_argument("--live-hls", type=Path, metavar="DIR", help="an HLS stream (index.m3u8 and segments) every channel plays, e.g. made with "
                      "ffmpeg -i test-fixtures/resources/trailer-sample.mp4 -c copy -hls_list_size 0 -f hls DIR/index.m3u8")
    args.add_argument("--clip", type=Path, metavar="MP4", help="the video the trailers and the addon's way play (default: the tiny test clip), "
                      "e.g. a long 1080p file for a memory or decoder soak on an emulator")
    args.add_argument("--addons", action="store_true", help="the server has one addon, \"alpha\", speaking the `x/app` protocol (ways to watch and to keep, a title search)")
    args.add_argument("--offers", action="store_true", help="with --addons: titles off the library have offers (see above)")
    args.add_argument("--catalog", action="store_true", help="with --addons: the addon has a catalogue (see above)")
    args.add_argument("--long-season", type=int, metavar="N", help="the first season of the series has N episodes")
    args.add_argument("--cards", action="store_true", help="with --addons: a search for a link is answered with search cards (see above)")
    args.add_argument("--kid", action="store_true", help="the profile is a kid's (no «Отдельная история»; its writes answer 403)")
    args.add_argument("--requests", action="store_true", help="kids' requests are open (see above): with --kid the profile asks, without it answers")
    args.add_argument("--family", action="store_true", help="other profiles have places in the library's titles («Семья»; see above)")
    args.add_argument("--resume-family", action="store_true", help="the places of the TV player's start prompt (implies --family; see above)")
    args.add_argument("--books", action="store_true", help="the library has a small EPUB and FB2 to read (see above)")
    args.add_argument("--lyrics", action="store_true", help="the first two tracks have lyrics (synced, with empty and instrumental lines; plain, with blank lines)")
    args.add_argument("--long-titles", action="store_true", help="the first track's title is too long for one line")
    args.add_argument("--lang", choices=["ru", "en"], default="", help="the profile's interface language (default: none chosen, English)")
    options = args.parse_args()
    ui_language[0] = options.lang
    music_options.update(lyrics=options.lyrics, long_titles=options.long_titles)
    ME["isKid"] = options.kid
    books_state["on"] = options.books
    requests_state["on"] = options.requests
    family_state["on"] = options.family or options.resume_family
    family_state["resume"] = options.resume_family
    if options.requests:
        sample_requests()
    addon["on"] = options.addons
    cards["on"] = options.cards
    addon.update(offers=options.offers, catalog=options.catalog, long=options.long_titles)
    if options.long_season:
        season_one["episodes"] = options.long_season
    live_hls[0] = options.live_hls
    if options.clip:
        CLIP = options.clip
    big["legacy"] = options.old_categories
    if options.channels:
        big["channels"] = options.channels
    if options.categories:
        big["categories"] = [f"{GROUPS[i % len(GROUPS)]}" + (f" {i // len(GROUPS) + 1}" if i >= len(GROUPS) else "") for i in range(options.categories)]
    Handler.embed_key = options.trailer
    Handler.movies = options.movies
    rebuild["pages_left"] = options.rebuild_after
    print(f"http://127.0.0.1:{options.port} (in an emulator: http://10.0.2.2:{options.port})", flush=True)
    ThreadingHTTPServer((options.host, options.port), Handler).serve_forever()
