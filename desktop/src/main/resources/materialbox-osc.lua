-- MaterialBox player controls for mpv (Windows app). Replaces mpv's own on-screen controller with
-- the layout the phone and TV use: title at the top, big play/pause with ±10 s in the middle, a
-- rounded seek bar with elapsed/remaining time, episode buttons, track menus and a Skip button.
-- The app talks to it with script messages (materialbox-info, materialbox-segments); the buttons
-- that need the app (next/previous episode) send materialbox-next / materialbox-prev back.

local mp = require "mp"
local utils = require "mp.utils"

-- Inside the app window (--wid), full screen belongs to the app: ask it instead of mpv.
local opts = { embedded = false }
require("mp.options").read_options(opts, "materialbox")

local info = { title = "", subtitle = "", hasNext = false, hasPrev = false, accent = "D0BCFF", fullscreen = false }

local function is_fs()
    if opts.embedded then return info.fullscreen end
    return mp.get_property_bool("fullscreen", false)
end
local function toggle_fs()
    if opts.embedded then mp.commandv("script-message", "materialbox-fullscreen") else mp.command("cycle fullscreen") end
end
local segments = {}
local dismissed = {}
local visible = true
local last_motion = mp.get_time()
local menu = nil          -- "audio" | "sub" | "speed"
local menu_from = 0       -- how far a menu longer than the screen is scrolled
local buttons = {}        -- hit areas rebuilt on every render
local hover = { x = -1, y = -1 }
local seeking = false
local overlay = mp.create_osd_overlay("ass-events")
local HIDE_AFTER = 2.5
local FONT = "Segoe UI"

-- ---------------------------------------------------------------- helpers

local function bgr(hex) return hex:sub(5, 6) .. hex:sub(3, 4) .. hex:sub(1, 2) end
local function esc(s) return (tostring(s or ""):gsub("\\", "\\\\"):gsub("{", "\\{"):gsub("}", "\\}"):gsub("\n", " ")) end

local function clock(sec)
    if not sec or sec < 0 then sec = 0 end
    sec = math.floor(sec)
    local h, m, s = math.floor(sec / 3600), math.floor(sec % 3600 / 60), sec % 60
    if h > 0 then return string.format("%d:%02d:%02d", h, m, s) end
    return string.format("%d:%02d", m, s)
end

local function rr(x, y, w, h, r)
    r = math.min(r, w / 2, h / 2)
    local k = r * 0.4477 -- 1 - 0.5523 (bezier circle constant)
    return string.format(
        "m %d %d l %d %d b %d %d %d %d %d %d l %d %d b %d %d %d %d %d %d l %d %d b %d %d %d %d %d %d l %d %d b %d %d %d %d %d %d ",
        x + r, y, x + w - r, y,
        x + w - k, y, x + w, y + k, x + w, y + r, x + w, y + h - r,
        x + w, y + h - k, x + w - k, y + h, x + w - r, y + h, x + r, y + h,
        x + k, y + h, x, y + h - k, x, y + h - r, x, y + r,
        x, y + k, x + k, y, x + r, y)
end

local lines = {}
local function shape(path, color, alpha)
    lines[#lines + 1] = string.format("{\\an7\\pos(0,0)\\bord0\\shad0\\1c&H%s&\\1a&H%s&\\p1}%s{\\p0}", bgr(color), alpha or "00", path)
end
local function text(x, y, an, size, s, color, alpha, bold)
    lines[#lines + 1] = string.format("{\\an%d\\pos(%d,%d)\\fn%s\\fs%d\\b%d\\bord0\\shad0\\1c&H%s&\\1a&H%s&}%s",
        an, x, y, FONT, size, bold and 1 or 0, bgr(color or "FFFFFF"), alpha or "00", esc(s))
end
local function button(x, y, w, h, action) buttons[#buttons + 1] = { x = x, y = y, w = w, h = h, action = action } end
local function inside(b, px, py) return px >= b.x and px <= b.x + b.w and py >= b.y and py <= b.y + b.h end
local function hovered(x, y, w, h) return hover.x >= x and hover.x <= x + w and hover.y >= y and hover.y <= y + h end

local function gradient(y0, y1, top_alpha, bottom_alpha, w)
    local steps = 16
    for i = 0, steps - 1 do
        local a = top_alpha + (bottom_alpha - top_alpha) * (i + 0.5) / steps
        local ya = math.floor(y0 + (y1 - y0) * i / steps)
        local yb = math.floor(y0 + (y1 - y0) * (i + 1) / steps)
        shape(string.format("m 0 %d l %d %d l %d %d l 0 %d", ya, w, ya, w, yb, yb), "000000", string.format("%02X", math.floor(a)))
    end
end

local function active_segment()
    local t = mp.get_property_number("time-pos")
    if not t then return nil end
    for i, s in ipairs(segments) do
        if t >= s.start and t < s["end"] - 1 and not dismissed[i] then return s, i end
    end
    return nil
end

-- ---------------------------------------------------------------- tracks and menus

local function tracks(kind)
    local out = {}
    for _, t in ipairs(mp.get_property_native("track-list") or {}) do
        if t.type == kind then out[#out + 1] = t end
    end
    return out
end

local function track_label(t)
    local parts = {}
    if t.title and t.title ~= "" then parts[#parts + 1] = t.title end
    if t.lang and t.lang ~= "" and (not t.title or not t.title:lower():find(t.lang:lower(), 1, true)) then parts[#parts + 1] = t.lang:upper() end
    if #parts == 0 then parts[#parts + 1] = (t.codec or "Track"):upper() end
    return table.concat(parts, " · ")
end

-- The app remembers the choice for the next episode.
local function picked(kind) mp.commandv("script-message", "materialbox-picked", kind) end

local function menu_items()
    local items = {}
    if menu == "audio" then
        for _, t in ipairs(tracks("audio")) do
            items[#items + 1] = { label = track_label(t), selected = t.selected, act = function() mp.set_property_number("aid", t.id); picked("audio") end }
        end
    elseif menu == "sub" then
        local any = false
        for _, t in ipairs(tracks("sub")) do if t.selected then any = true end end
        items[#items + 1] = { label = "Off", selected = not any, act = function() mp.set_property("sid", "no"); picked("sub") end }
        for _, t in ipairs(tracks("sub")) do
            items[#items + 1] = { label = track_label(t), selected = t.selected, act = function() mp.set_property_number("sid", t.id); picked("sub") end }
        end
    elseif menu == "speed" then
        local cur = mp.get_property_number("speed", 1)
        for _, v in ipairs({ 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2 }) do
            items[#items + 1] = { label = (v == 1 and "Normal" or (tostring(v) .. "×")), selected = math.abs(cur - v) < 0.01,
                act = function() mp.set_property_number("speed", v) end }
        end
    end
    return items
end

-- ---------------------------------------------------------------- render

local function render()
    lines, buttons = {}, {}
    local w, h = mp.get_osd_size()
    if not w or w <= 0 then return end
    overlay.res_x, overlay.res_y = w, h
    local s = math.max(0.6, math.min(h / 1080, w / 1920) * 1.0)
    local accent = info.accent or "D0BCFF"
    local pos = mp.get_property_number("time-pos", 0)
    local dur = mp.get_property_number("duration", 0)
    local paused = mp.get_property_bool("pause", false)

    if visible then
        -- Shade at the top and bottom only, like the phone.
        gradient(0, 190 * s, 170, 255, w)
        gradient(h - 260 * s, h, 255, 150, w)

        -- Top: back, title, episode.
        local bx, by, bs = 28 * s, 26 * s, 52 * s
        shape(rr(bx, by, bs, bs, bs / 2), "FFFFFF", hovered(bx, by, bs, bs) and "C0" or "E0")
        local cx, cy = bx + bs / 2, by + bs / 2
        shape(string.format("m %d %d l %d %d l %d %d l %d %d l %d %d l %d %d",
            cx + 2 * s, cy - 11 * s, cx + 6 * s, cy - 7 * s, cx - 1 * s, cy, cx + 6 * s, cy + 7 * s, cx + 2 * s, cy + 11 * s, cx - 9 * s, cy), "FFFFFF")
        button(bx, by, bs, bs, function() mp.command("quit") end)
        text(bx + bs + 18 * s, by + 2 * s, 7, 30 * s, info.title, "FFFFFF", "00", true)
        if info.subtitle ~= "" then text(bx + bs + 18 * s, by + 38 * s, 7, 22 * s, info.subtitle, "FFFFFF", "50") end

        -- Top right: a glass pill with Audio, Subtitles, Speed and full screen.
        local chips = {
            { label = "Audio", id = "audio" },
            { label = "Subtitles", id = "sub" },
            { label = (function() local sp = mp.get_property_number("speed", 1); return sp == 1 and "1×" or (tostring(sp) .. "×") end)(), id = "speed" },
            { label = is_fs() and "Exit full screen" or "Full screen", id = "fs" },
        }
        local ph, pad, gap = 48 * s, 20 * s, 6 * s
        local widths, total = {}, 0
        for i, c in ipairs(chips) do widths[i] = (#c.label * 11 + 20) * s; total = total + widths[i] end
        total = total + gap * (#chips - 1) + pad
        local px, py = w - 28 * s - total, 28 * s
        shape(rr(px, py, total, ph, ph / 2), "202020", "50")
        local x = px + pad / 2
        for i, c in ipairs(chips) do
            local on = (menu == c.id)
            if on or hovered(x, py, widths[i], ph) then shape(rr(x, py + 5 * s, widths[i], ph - 10 * s, (ph - 10 * s) / 2), on and accent or "FFFFFF", on and "20" or "D8") end
            text(x + widths[i] / 2, py + ph / 2, 5, 20 * s, c.label, on and "1D1B20" or "FFFFFF", "00", true)
            button(x, py, widths[i], ph, function()
                if c.id == "fs" then toggle_fs(); menu = nil
                elseif menu == c.id then menu = nil
                else menu = c.id; menu_from = 0 end
            end)
            x = x + widths[i] + gap
        end

        -- Middle: −10, play/pause, +10 in glass circles.
        local mx, my = w / 2, h / 2
        local big, small, spread = 96 * s, 68 * s, 150 * s
        local function circle(cx2, cy2, d, act)
            shape(rr(cx2 - d / 2, cy2 - d / 2, d, d, d / 2), "000000", hovered(cx2 - d / 2, cy2 - d / 2, d, d) and "40" or "70")
            button(cx2 - d / 2, cy2 - d / 2, d, d, act)
        end
        circle(mx - spread, my, small, function() mp.commandv("seek", "-10", "relative", "exact") end)
        text(mx - spread, my, 5, 24 * s, "−10", "FFFFFF", "00", true)
        circle(mx + spread, my, small, function() mp.commandv("seek", "10", "relative", "exact") end)
        text(mx + spread, my, 5, 24 * s, "+10", "FFFFFF", "00", true)
        circle(mx, my, big, function() mp.command("cycle pause") end)
        if paused then
            local k = 34 * s
            shape(string.format("m %d %d l %d %d l %d %d", mx - 0.32 * k, my - 0.5 * k, mx + 0.55 * k, my, mx - 0.32 * k, my + 0.5 * k), "FFFFFF")
        else
            local bw, bh = 10 * s, 34 * s
            shape(rr(mx - 14 * s, my - bh / 2, bw, bh, 3 * s) .. rr(mx + 4 * s, my - bh / 2, bw, bh, 3 * s), "FFFFFF")
        end

        -- Bottom: thick rounded seek bar, elapsed and remaining time.
        local sx, sw = 48 * s, w - 96 * s
        local sy = h - 104 * s
        local over = hovered(sx, sy - 14 * s, sw, 36 * s) or seeking
        local th = (over and 12 or 8) * s
        shape(rr(sx, sy - th / 2, sw, th, th / 2), "FFFFFF", "B0")
        if dur > 0 then
            local fw = math.max(th, sw * math.min(1, pos / dur))
            shape(rr(sx, sy - th / 2, fw, th, th / 2), accent, "00")
            for _, seg in ipairs(segments) do
                local a, b = sx + sw * seg.start / dur, sx + sw * seg["end"] / dur
                shape(rr(a, sy + th / 2 + 3 * s, math.max(2, b - a), 3 * s, 1.5 * s), "FFFFFF", "70")
            end
            if over and hover.x >= sx and hover.x <= sx + sw then
                local t = dur * (hover.x - sx) / sw
                local lbl = clock(t)
                local lw = (#lbl * 12 + 24) * s
                shape(rr(hover.x - lw / 2, sy - 58 * s, lw, 36 * s, 18 * s), "000000", "40")
                text(hover.x, sy - 40 * s, 5, 20 * s, lbl, "FFFFFF", "00", true)
            end
        end
        button(sx, sy - 14 * s, sw, 36 * s, function(px2)
            if dur > 0 then mp.commandv("seek", tostring(dur * math.max(0, math.min(1, (px2 - sx) / sw))), "absolute", "exact") end
        end)
        text(sx, sy + 20 * s, 7, 22 * s, clock(pos), "FFFFFF", "00", true)
        if dur > 0 then text(sx + sw, sy + 20 * s, 9, 22 * s, "−" .. clock(dur - pos), "FFFFFF", "30", true) end

        -- Episode buttons under the bar, in the middle.
        local ey, eh = h - 60 * s, 40 * s
        local function pill(label, xx, act)
            local pw = (#label * 10 + 32) * s
            shape(rr(xx, ey, pw, eh, eh / 2), "000000", hovered(xx, ey, pw, eh) and "40" or "70")
            text(xx + pw / 2, ey + eh / 2, 5, 19 * s, label, "FFFFFF", "00", true)
            button(xx, ey, pw, eh, act)
            return pw
        end
        local labels = {}
        if info.hasPrev then labels[#labels + 1] = { "‹  Previous", function() mp.commandv("script-message", "materialbox-prev") end } end
        if info.hasNext then labels[#labels + 1] = { "Next episode  ›", function() mp.commandv("script-message", "materialbox-next") end } end
        local tw = 0
        for _, l in ipairs(labels) do tw = tw + (#l[1] * 10 + 32) * s + 12 * s end
        local ex = w / 2 - tw / 2
        for _, l in ipairs(labels) do ex = ex + pill(l[1], ex, l[2]) + 12 * s end

        -- Track/speed menu under the pill.
        if menu then
            local items = menu_items()
            local rw, rh = 340 * s, 46 * s
            local mx2, my2 = w - 28 * s - rw, py + ph + 10 * s
            local fits = math.max(3, math.floor((h - my2 - 40 * s) / rh))
            menu_from = math.max(0, math.min(menu_from, #items - fits))
            local mh = math.max(1, math.min(fits, #items)) * rh + 16 * s
            shape(rr(mx2, my2, rw, mh, 20 * s), "1D1B20", "18")
            -- Clicks in the panel's padding do nothing. The last button at a place wins, so its items come after it.
            button(mx2, my2, rw, mh, function() end)
            if #items > fits then
                local bar = mh - 40 * s
                shape(rr(mx2 + rw - 5 * s, my2 + 20 * s + bar * menu_from / #items, 3 * s, bar * fits / #items, 1.5 * s), "FFFFFF", "60")
            end
            if #items == 0 then text(mx2 + 20 * s, my2 + 8 * s + rh / 2, 4, 20 * s, "None in this video", "FFFFFF", "60") end
            for i = menu_from + 1, math.min(#items, menu_from + fits) do
                local it = items[i]
                local iy = my2 + 8 * s + (i - 1 - menu_from) * rh
                if hovered(mx2, iy, rw, rh) then shape(rr(mx2 + 6 * s, iy, rw - 12 * s, rh, 14 * s), "FFFFFF", "E0") end
                if it.selected then text(mx2 + 22 * s, iy + rh / 2, 4, 20 * s, "✓", accent, "00", true) end
                text(mx2 + 52 * s, iy + rh / 2, 4, 20 * s, it.label, it.selected and accent or "FFFFFF", "00", it.selected)
                button(mx2, iy, rw, rh, function() it.act(); menu = nil end)
            end
        end
    end

    -- Skip button: shown during openings/endings even when the controls are hidden.
    local seg, idx = active_segment()
    if seg then
        local label = (seg.label or "Skip") .. "  ›"
        local bh = 52 * s
        local bw = (#label * 11 + 44) * s
        local bx2 = w - 48 * s - bw
        local by2 = visible and (h - 190 * s) or (h - 110 * s)
        shape(rr(bx2, by2, bw, bh, bh / 2), "FFFFFF", hovered(bx2, by2, bw, bh) and "00" or "10")
        text(bx2 + bw / 2, by2 + bh / 2, 5, 22 * s, label, "1D1B20", "00", true)
        button(bx2, by2, bw, bh, function() mp.commandv("seek", tostring(seg["end"]), "absolute", "exact") end)
        local xs = 40 * s
        local xx, xy = bx2 - xs - 10 * s, by2 + (bh - xs) / 2
        shape(rr(xx, xy, xs, xs, xs / 2), "000000", "50")
        text(xx + xs / 2, xy + xs / 2, 5, 22 * s, "✕", "FFFFFF", "00", true)
        button(xx, xy, xs, xs, function() dismissed[idx] = true end)
    end

    overlay.data = table.concat(lines, "\n")
    overlay:update()
end

-- ---------------------------------------------------------------- showing and hiding

-- Subtitles move up while the controls show, so the seek bar never covers them.
local base_margin = nil
local function lift_subtitles(up)
    if base_margin == nil then base_margin = mp.get_property_number("sub-margin-y", 22) end
    mp.set_property_number("sub-margin-y", up and math.max(base_margin, 150) or base_margin)
end

local function show()
    last_motion = mp.get_time()
    if not visible then visible = true; lift_subtitles(true) end
    render()
end

local function idle_check()
    local paused = mp.get_property_bool("pause", false)
    if visible and not paused and not menu and not seeking and mp.get_time() - last_motion > HIDE_AFTER then
        visible = false
        lift_subtitles(false)
        render()
    elseif visible or active_segment() then
        render()
    end
end

-- Four refreshes a second: enough for the clock and seek bar, and cheap on the battery.
mp.add_periodic_timer(0.25, idle_check)

mp.observe_property("mouse-pos", "native", function(_, m)
    if not m then return end
    local moved = (m.x ~= hover.x or m.y ~= hover.y)
    hover.x, hover.y = m.x, m.y
    if moved and m.hover ~= false then show() end
end)
mp.observe_property("pause", "bool", function() show() end)
mp.observe_property("fullscreen", "bool", function() render() end)
mp.observe_property("osd-dimensions", "native", function() render() end)

-- ---------------------------------------------------------------- input

local function click()
    local m = mp.get_property_native("mouse-pos")
    if m then hover.x, hover.y = m.x, m.y end
    local hit = nil
    for i = #buttons, 1, -1 do
        if inside(buttons[i], hover.x, hover.y) then hit = buttons[i]; break end
    end
    if hit then hit.action(hover.x, hover.y)
    elseif menu then menu = nil
    elseif not visible then show(); return
    else mp.command("cycle pause") end
    show()
end

mp.add_forced_key_binding("MBTN_LEFT", "mb-click", click)
local function double_click()
    for _, b in ipairs(buttons) do if inside(b, hover.x, hover.y) then return end end
    toggle_fs()
end
if opts.embedded then
    -- Inside the app, mpv doesn't see the mouse itself; the app forwards it and reports double-clicks.
    mp.register_script_message("materialbox-dblclick", double_click)
else
    mp.add_forced_key_binding("MBTN_LEFT_DBL", "mb-dbl", double_click)
end
mp.add_forced_key_binding("SPACE", "mb-space", function() mp.command("cycle pause"); show() end)
mp.add_forced_key_binding("k", "mb-k", function() mp.command("cycle pause"); show() end)
mp.add_forced_key_binding("LEFT", "mb-left", function() mp.commandv("seek", "-10", "relative", "exact"); show() end, { repeatable = true })
mp.add_forced_key_binding("RIGHT", "mb-right", function() mp.commandv("seek", "10", "relative", "exact"); show() end, { repeatable = true })
mp.add_forced_key_binding("j", "mb-j", function() mp.commandv("seek", "-10", "relative", "exact"); show() end, { repeatable = true })
mp.add_forced_key_binding("l", "mb-l", function() mp.commandv("seek", "10", "relative", "exact"); show() end, { repeatable = true })
mp.add_forced_key_binding("UP", "mb-up", function() mp.command("add volume 5"); mp.osd_message("Volume " .. mp.get_property("volume") .. "%", 1) end, { repeatable = true })
mp.add_forced_key_binding("DOWN", "mb-down", function() mp.command("add volume -5"); mp.osd_message("Volume " .. mp.get_property("volume") .. "%", 1) end, { repeatable = true })
local function scroll_menu(by) if menu then menu_from = math.max(0, menu_from + by); show(); return true end end
mp.add_forced_key_binding("WHEEL_UP", "mb-wup", function() if scroll_menu(-1) then return end; mp.command("add volume 5"); mp.osd_message("Volume " .. mp.get_property("volume") .. "%", 1) end)
mp.add_forced_key_binding("WHEEL_DOWN", "mb-wdown", function() if scroll_menu(1) then return end; mp.command("add volume -5"); mp.osd_message("Volume " .. mp.get_property("volume") .. "%", 1) end)
mp.add_forced_key_binding("m", "mb-mute", function() mp.command("cycle mute"); mp.osd_message(mp.get_property_bool("mute") and "Muted" or "Sound on", 1) end)
mp.add_forced_key_binding("f", "mb-f", toggle_fs)
mp.add_forced_key_binding("ESC", "mb-esc", function()
    if menu then menu = nil; render()
    elseif is_fs() then toggle_fs()
    else mp.command("quit") end
end)
mp.add_forced_key_binding("n", "mb-next", function() if info.hasNext then mp.commandv("script-message", "materialbox-next") end end)
mp.add_forced_key_binding("p", "mb-prev", function() if info.hasPrev then mp.commandv("script-message", "materialbox-prev") end end)
mp.add_forced_key_binding("s", "mb-skip", function()
    local seg = active_segment()
    if seg then mp.commandv("seek", tostring(seg["end"]), "absolute", "exact") end
end)
mp.add_forced_key_binding("ENTER", "mb-enter", function()
    local seg = active_segment()
    if seg then mp.commandv("seek", tostring(seg["end"]), "absolute", "exact") end
end)

-- ---------------------------------------------------------------- messages from the app

mp.register_script_message("materialbox-info", function(raw)
    local t = utils.parse_json(raw or "")
    if type(t) == "table" then
        info.title = t.title or info.title
        info.subtitle = t.subtitle or ""
        info.hasNext = t.hasNext == true
        info.hasPrev = t.hasPrev == true
        if t.accent and #t.accent == 6 then info.accent = t.accent:upper() end
        info.fullscreen = t.fullscreen == true
    end
    show()
end)

mp.register_script_message("materialbox-segments", function(raw)
    local t = utils.parse_json(raw or "")
    segments, dismissed = {}, {}
    if type(t) == "table" then
        for _, seg in ipairs(t) do
            if seg.start and seg["end"] then segments[#segments + 1] = { start = seg.start, ["end"] = seg["end"], label = seg.label } end
        end
    end
    render()
end)

mp.register_event("file-loaded", function() dismissed = {}; lift_subtitles(visible); show() end)
