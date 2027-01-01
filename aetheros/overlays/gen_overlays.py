#!/usr/bin/env python3
"""Build the aetherOS runtime resource overlays (RROs) for a LineageOS build.

    python3 gen_overlays.py --apks <dir> --rom-overlays <dir> --wallpaper <jpg> --font <otf> \
        --out <dir> --key <key.pk8> --cert <cert.x509.pem> --build-tools <dir> --android-jar <jar>

--apks holds the target APKs taken from the ROM being rebranded (file names in
TARGETS). --rom-overlays holds the ROM's own overlays, in sub-folders named
after their partition (vendor/, product/, system_ext/...).

Every overlaid resource is written in every configuration (locale, density...)
that the target or any lower-ranked ROM overlay defines it in: a better
matching configuration elsewhere would win over ours (this is why the first
wallpaper overlay, nodpi only, lost to LineageOS' xxhdpi one). A ROM overlay
that outranks ours (a later partition, or product with a higher priority)
and defines the same resource stops the build. After linking, each overlay is
dumped again and every value is compared with what was meant.

No visible "LineageOS" or "Lineage" stays in the texts overlaid here. Where a
text describes a LineageOS service (statistics go to LineageOS' server, the
privacy policy is LineageOS'), it is rewritten to say so without the name
("the project aetherOS is based on") rather than claimed for aetherOS.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from vectors import Text, path_data  # noqa: E402
import welcome_lottie  # noqa: E402

NAME = "aetherOS"
VERSION = "27"
CODENAME = "Río de Janeiro"
REPO = "https://github.com/vHydraLabs/aetherKernel"
BRANCH = "ccr-91b90d30-rh3imx"
DOCS = f"{REPO}/blob/{BRANCH}/docs/AETHEROS.md"
OTA_URL = f"https://raw.githubusercontent.com/vHydraLabs/aetherKernel/{BRANCH}/aetheros/ota/{{device}}.json"
PRIORITY = 10
PARTITION = "product"
# Static overlay order: a later partition beats an earlier one; inside one
# partition the higher android:priority wins.
PARTITIONS = ["system", "vendor", "odm", "oem", "product", "system_ext"]

# Shade panel alphas (LineageOS: fg 0.32, bg 0.32, scrim 0.4).
GLASS = {"fg": 0.2, "bg": 0.22, "scrim": 0.28}
# aetherOS mark (the "A" of Aether Kernel Manager's icon), in a 108 viewport.
MARK = [(54, 30), (74, 70), (66, 70), (54, 45), (42, 70), (34, 70)]

# --- string rules: (config, value) -> new value -----------------------------

NAMES = [("لینیِج اواِس", NAME), ("LineageOS", NAME), ("lineageOS", NAME), ("Lineage OS", NAME),
         ("لینیِج", NAME), ("Lineage", NAME)]


def brand(cfg, v):
    for old, new in NAMES:
        v = v.replace(old, new)
    return v


def const(c):
    return lambda cfg, v: c


def text(en, es):
    """Our own wording (English; Spanish for es-* locales), in every locale."""
    return lambda cfg, v: es if cfg == "es" or cfg.startswith("es-") else en


UPSTREAM_STATS_EN = ("Send anonymous statistics to the project aetherOS is based on: non-personal "
                     "data that counts installations across devices, including a unique identifier "
                     "that does not reveal who you are. It is sent at most once a day.")
UPSTREAM_STATS_ES = ("Enviar estadísticas anónimas al proyecto en el que se basa aetherOS: datos no "
                     "personales que cuentan instalaciones entre dispositivos, con un identificador "
                     "único que no revela quién sos. Se envían como mucho una vez por día.")

def squircle_path(n=5.0, per_quadrant=24):
    """Icon mask (100 x 100 viewport, as config_icon_mask): the superellipse
    |x|^n + |y|^n = 1, a square with continuous rounded corners like iOS app icons
    (LineageOS sets a circle). Points evenly spaced along the curve (by arc
    length), joined by Catmull-Rom cubic Beziers; the first quadrant is mirrored
    into the others, so the shape is exactly symmetric."""
    import math
    dense = []
    for i in range(4001):                       # first quadrant, (1, 0) -> (0, 1)
        t = (math.pi / 2) * i / 4000
        dense.append((math.cos(t) ** (2 / n), math.sin(t) ** (2 / n)))
    acc = [0.0]
    for a, b in zip(dense, dense[1:]):
        acc.append(acc[-1] + math.dist(a, b))
    q, j = [], 0
    for k in range(per_quadrant):
        target = acc[-1] * k / per_quadrant
        while acc[j + 1] < target:
            j += 1
        u = (target - acc[j]) / (acc[j + 1] - acc[j])
        q.append(tuple(dense[j][m] + u * (dense[j + 1][m] - dense[j][m]) for m in (0, 1)))
    unit = (q + [(-y, x) for x, y in q] + [(-x, -y) for x, y in q] + [(y, -x) for x, y in q])
    pts = [(50 + 50 * x, 50 - 50 * y) for x, y in unit]
    k = len(pts)
    f = lambda v: f"{v:.3f}".rstrip("0").rstrip(".")
    d = [f"M{f(pts[0][0])} {f(pts[0][1])}"]
    for i in range(k):
        p0, p1, p2, p3 = pts[i - 1], pts[i], pts[(i + 1) % k], pts[(i + 2) % k]
        c1 = (p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6)
        c2 = (p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6)
        d.append(f"C{f(c1[0])} {f(c1[1])} {f(c2[0])} {f(c2[1])} {f(p2[0])} {f(p2[1])}")
    return " ".join(d) + "Z"


STRINGS = {
    "platform-res.apk": {
        "lineage_version": brand,              # About phone: "aetherOS version"
        "lineage_updates": brand,              # Settings > System > "aetherOS updates"
        "lineageos_system_label": brand,
        "lineage_api_level": brand,
        "permdesc_useHardwareFramework": brand,
        "permdesc_writeSecureSettings": brand,
        "permdesc_writeSettings": brand,
        "permlab_writeSecureSettings": brand,
        "permlab_writeSettings": brand,
    },
    "LineageSetupWizard.apk": {
        "os_name": const(NAME),                # "Welcome to aetherOS"
        "setup_services": brand,
        "update_recovery_title": brand,
        "update_recovery_setting": brand,
        "update_recovery_description": brand,
        # The metrics switch enables LineageOS' statistics (on by default in the wizard).
        # Its format arguments (wording with the OS name) are no longer used.
        "services_metrics_label": text(UPSTREAM_STATS_EN, UPSTREAM_STATS_ES),
        "services_pp_explanation": text(
            "These services work for you to extend the capabilities of your device. Statistics "
            "are handled under the privacy policy of the project aetherOS is based on, linked below.",
            "Estos servicios amplían las capacidades de tu dispositivo. Las estadísticas se tratan "
            "según la política de privacidad del proyecto en el que se basa aetherOS, enlazada abajo."),
        "services_privacy_policy_uri": const(f"{DOCS}#legal-and-privacy"),
    },
    "Updater.apk": {
        "brand_name": brand,
        "header_build_version": const(f"{NAME} {VERSION} {CODENAME}"),
        "list_build_version": const(f"{NAME} {VERSION}"),
        "list_build_version_date": const(f"{NAME} {VERSION} - %2$s"),
        "header_download_url": const("github.com/vHydraLabs/aetherKernel"),
        "menu_downloads_url": const(f"{REPO}/releases"),
        # "Recent changes" in the Updater's menu: what each build brings, in Spanish.
        "menu_changelog_url": const(f"{REPO}/blob/{BRANCH}/aetheros/ota/NOVEDADES.md"),
        "report_issue_url": const(f"{REPO}/issues"),
        "blocked_update_info_url": const(f"{DOCS}#updates"),
        "updater_server_url": const(OTA_URL),
    },
    "LineageParts.apk": {
        "lineageparts_title": brand,
        "egg_title": brand,
        "privacy_settings_category": brand,
        "trust_feature_security_patches_explain": brand,
        "anonymous_statistics_title": text("Anonymous statistics", "Estadísticas anónimas"),
        "anonymous_statistics_summary": text(
            "Send anonymous install statistics to the project aetherOS is based on",
            "Enviar estadísticas anónimas de instalación al proyecto en el que se basa aetherOS"),
        "anonymous_statistics_warning": text(UPSTREAM_STATS_EN, UPSTREAM_STATS_ES),
    },
    "Settings.apk": {"lineagelicense_title": brand},
    "AdvancedDisplay.apk": {"mdnie_scenario_ui": brand},
    "LineageSettingsProvider.apk": {"app_name": brand},
    "Dialer.apk": {"helplines_contact_url": const("github.com/vHydraLabs/aetherKernel")},
    "Launcher3QuickStep.apk": {"lineageos_app_name": const("aether Launcher")},
    # App icon shape for the whole system and the launcher (when no shape is picked
    # in its settings): rounded square instead of LineageOS' circle.
    "framework-res.apk": {"config_icon_mask": const(squircle_path())},
}

# Overlay package suffix per target APK.
SHORT = {
    "platform-res.apk": "platform", "LineageSetupWizard.apk": "setupwizard", "Updater.apk": "updater",
    "LineageParts.apk": "lineageparts", "Settings.apk": "settings", "AdvancedDisplay.apk": "advanceddisplay",
    "LineageSettingsProvider.apk": "lineagesettings", "Dialer.apk": "dialer",
    "Launcher3QuickStep.apk": "launchername", "Twelve.apk": "twelve", "framework-res.apk": "android",
    "SystemUI.apk": "systemui", "messaging.apk": "messaging", "Contacts.apk": "contacts",
    "Aperture.apk": "aperture", "Glimpse.apk": "glimpse", "DocumentsUI.apk": "documentsui",
    "DeskClock.apk": "deskclock", "Etar.apk": "etar", "ExactCalculator.apk": "calculator",
    "Jelly.apk": "jelly", "Recorder.apk": "recorder",
}

# App icons (aetheros/icons, cut from the project's icon sheets by cut_sheets.py):
# apk -> (icon file, the resources its launcher entries show). Each resource, in
# every config, becomes an adaptive icon whose background is the overlay's own
# bitmap (108 dp layer, the icon in its middle 72 dp) and whose foreground is empty.
ICONS_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "icons")
APP_ICONS = {
    "Dialer.apk": ("phone", ["mipmap/ic_launcher"]),
    "messaging.apk": ("messages", ["mipmap/ic_launcher"]),
    "Contacts.apk": ("contacts", ["mipmap/ic_launcher"]),
    "Aperture.apk": ("camera", ["mipmap/ic_launcher"]),
    "Glimpse.apk": ("gallery", ["mipmap/ic_launcher"]),
    "Twelve.apk": ("music", ["mipmap/ic_launcher"]),
    "DocumentsUI.apk": ("files", ["mipmap/ic_launcher", "drawable/launcher_icon"]),
    "DeskClock.apk": ("clock", ["mipmap/ic_launcher"]),
    "Etar.apk": ("calendar", ["mipmap/ic_launcher", "mipmap/ic_launcher_round"]),
    "ExactCalculator.apk": ("calculator", ["mipmap/ic_launcher"]),
    "Jelly.apk": ("browser", ["mipmap/ic_launcher"]),
    "Recorder.apk": ("recorder", ["mipmap/ic_launcher"]),
    "Settings.apk": ("settings", ["drawable/ic_launcher_settings"]),
}
ICON_RES = "aetheros_app_icon"
ADAPTIVE_ICON = ('<?xml version="1.0" encoding="utf-8"?>\n'
                 '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                 f'    <background android:drawable="@drawable/{ICON_RES}" />\n'
                 '    <foreground android:drawable="@android:color/transparent" />\n'
                 '</adaptive-icon>\n')

# Quick Settings tiles (SystemUI CommonTileDefaults, lineage-24.0): LineageOS draws
# an off tile as a pill and an on tile as a 24 dp rounded rectangle, and morphs
# between them. aetherOS: round toggles in both states (the look of ColorOS 17's
# control center, built from Android's own tiles): Compose clamps a corner to half
# the side, so a wide tile is a pill and an icon-only tile a circle; every icon
# background a circle.
QS_TILE_DIMENS = {
    "common_tile_default_active_tile_corner_radius": "50dp",
    "common_tile_default_inactive_tile_corner_radius": "50dp",
    "common_tile_default_active_icon_corner_radius": "50dp",
    "common_tile_default_inactive_icon_corner_radius": "50dp",
}

# Notifications (ColorOS-like separate cards): every card fully round, also where two
# cards meet (LineageOS squares those corners to 4 dp), and 8 dp of air between cards
# (NotificationStackScrollLayout's padding between elements, 2 dp upstream).
NOTIF_DIMENS = {
    "notification_corner_radius": "30dp",
    "notification_corner_radius_small": "30dp",
    "notification_divider_height": "8dp",
}

# Volume panel: a wider, taller vertical slider (52 x 254 dp -> 64 x 280 dp), the
# panel and the floating sliders as pills, the ringer mode button as a circle.
VOLUME_DIMENS = {
    "volume_dialog_width": "72dp",
    "volume_dialog_window_width": "188dp",
    "volume_dialog_slider_width": "64dp",
    "volume_dialog_slider_height": "280dp",
    "volume_dialog_background_corner_radius": "36dp",
    "volume_dialog_floating_slider_background_corner_radius": "32dp",
    "volume_dialog_ringer_selected_button_background_radius": "24dp",
}

# Shade blur: LineageOS 34 dp, frosted 48 dp.
BLUR_DIMENS = {"max_shade_window_blur_radius": "48dp"}
SYSUI_DIMENS = {**QS_TILE_DIMENS, **NOTIF_DIMENS, **VOLUME_DIMENS, **BLUR_DIMENS}

# AMOLED shade: optional (aetherSettings turns it on with `cmd overlay enable`), so a
# separate, non-static overlay on android. At night the shade's panels are pure black
# and opaque; by day they are the glass ones.
AMOLED_SHADE = "AmoledShade"

# Dark mode, AMOLED: SettingsLib's page backgrounds (each app's own colours, which
# point at Android's dynamic system_* colours) in pure black at night; cards
# (settingslib_materialColorSurfaceBright) stay dark grey. Day colours unchanged.
AMOLED_APPS = ("Settings.apk", "LineageParts.apk", "AdvancedDisplay.apk")
# By day the same page colours are a neutral light grey and the cards
# (settingslib_materialColorSurfaceBright) white, instead of Material's tinted
# tones; at night the cards are a neutral dark grey.
PAGE_DAY = "#fff3f3f4"
CARD_DAY, CARD_NIGHT = "#ffffffff", "#ff1f1f21"

# Frosted glass in SystemUI: Quick Settings tiles (inactive: surfaceEffect1, the
# icon circle of two-target tiles: surfaceEffect2), notification cards
# (surfaceEffect1; lineage-24.0 builds with notification_row_transparency on),
# the area behind the notification stack (surfaceEffect0) and the notification
# row's buttons (surfaceEffect3). SystemUI reads them from framework's
# customColorSurfaceEffect0..3 (AndroidColorScheme, ShadeColors), aliases of the
# dynamic system_surface_effect_* colours; the aliases are overlaid, so Monet's
# overlay (which sets system_*) does not undo it. White glass, more transparent
# at night. Over an opaque panel (blur off, battery saver) they still read.
SURFACE_EFFECT = {   # name: (day, night)
    "customColorSurfaceEffect0": ("#26ffffff", "#14ffffff"),
    "customColorSurfaceEffect1": ("#b8ffffff", "#38ffffff"),
    "customColorSurfaceEffect2": ("#e0ffffff", "#52ffffff"),
    "customColorSurfaceEffect3": ("#99ffffff", "#2effffff"),
}
AMOLED_COLORS = ("Background", "Surface", "SurfaceDim", "SurfaceContainer",
                 "SurfaceContainerLow", "SurfaceContainerLowest")

# LineageOS' teal (#167c80, Etar's #41c3b1) where apps hard-code it: the accent
# colour instead (Monet, so it follows aetherSettings' "Color de acento").
ACCENT_DAY, ACCENT_NIGHT = "@android:color/system_accent1_600", "@android:color/system_accent1_200"
ACCENT_COLORS = {
    "Updater.apk": {"brand_primary": (ACCENT_DAY, ACCENT_NIGHT)},
    "LineageSetupWizard.apk": {"lineage_accent": (ACCENT_DAY, ACCENT_NIGHT)},
    "Etar.apk": {"colorPrimary": (ACCENT_DAY, ACCENT_NIGHT),
                 "colorPrimaryDark": ("@android:color/system_accent1_700", "@android:color/system_accent1_300"),
                 "month_week_num_color": (ACCENT_DAY, ACCENT_NIGHT)},
}

# Lock screen shortcuts: LineageOS keeps AOSP's defaults (Home controls and Wallet,
# which show nothing without Google's apps) and does not let the user pick them.
# aetherOS: flashlight and camera, changeable in Wallpaper & style.
LOCK_SHORTCUTS = ["bottom_start:flashlight", "bottom_end:camera"]

# Lock screen clock, ColorOS-like: larger (the large clock, shown with no
# notifications, stacks hours over minutes; the small one, with notifications, is
# one line). Per screen height bucket, as SystemUI's own values; the S20 FE
# (914 dp tall) takes h800dp. Bolder glyphs: aetheros/systemui/patches.py.
CLOCK_DIMENS = {
    "large_clock_text_size": {"": "170dp", "h700dp": "200dp", "h800dp": "230dp"},
    "small_clock_text_size": {"": "100dp"},
}
# Shade header clock, ColorOS-like: bigger once the shade is pulled down. SystemUI
# scales the 14 sp header clock by this factor (qs_header.xml's Transform, pivot
# at the row's vertical centre; ShadeHeaderController pads the carrier text by the
# same factor). 2.57 -> 3.2: digits about 32 dp tall, in a row as tall as the
# status bar (120 px, 46 dp on the S20 FE), so they stay clear of the date below.
HEADER_CLOCK_SCALE = ("2.57", "3.2")
# Long press on the lock screen: straight to aetherOS' wallpaper and clock picker
# (aetherSettings), as HyperOS does; AOSP has it off. SystemUI opens the picker
# with ACTION_SET_WALLPAPER, limited to this package.
WALLPAPER_PICKER = "dev.aether.settings"

PSEUDO = re.compile(r"(^|-)(en-rXA|ar-rXB|en-rXC)(-|$)")   # developer pseudo-locales
LEFTOVER = re.compile(r"lineage|لینیِج", re.I)


def run(*cmd, **kw):
    return subprocess.run(cmd, check=True, capture_output=True, text=True, **kw).stdout


class Apk:
    """Resources of one APK, from aapt2 dump: {type/name: {config: value}} (value: text or file)."""

    def __init__(self, aapt2, path):
        self.path = path
        self.res = {}
        cur = last = None
        for line in run(aapt2, "dump", "resources", path).splitlines():
            m = re.match(r"\s+resource 0x[0-9a-f]+ (\S+)$", line)
            if m:
                cur = self.res.setdefault(m.group(1), {})
                last = None
                continue
            if re.match(r"\s*(Package|type) ", line):
                cur = last = None
                continue
            m = re.match(r"      \(([A-Za-z0-9+_-]*)\) (.*)$", line)
            if cur is not None and m:
                last = m.group(1)
                cur[last] = m.group(2)
            elif cur is not None and last is not None:
                # A line break inside a string value: aapt2 prints the rest on the
                # next lines, indented like the value lines (6 spaces).
                cur[last] += "\n" + (line[6:] if line.startswith("      ") else line)
        man = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", path)
        m = re.search(r'package="([^"]+)"', man)
        self.package = m.group(1) if m else None
        m = re.search(r'targetPackage\(0x[0-9a-f]+\)="([^"]+)"', man)
        self.target = m.group(1) if m else None
        m = re.search(r"priority\(0x[0-9a-f]+\)=(-?\d+)", man)
        self.priority = int(m.group(1)) if m else 0

    def string(self, name):
        """{config: plain text} of string/name (styled strings give their text)."""
        out = {}
        for cfg, v in self.res.get("string/" + name, {}).items():
            m = re.match(r'(?:\(styled string\) )?"(.*)"(?: [a-z]+:\d+,\d+)*$', v, re.S)
            if m:
                out[cfg] = m.group(1)
        return out


class Rom:
    def __init__(self, aapt2, apks_dir, overlays_dir):
        self.aapt2 = aapt2
        self.apks = {f: Apk(aapt2, os.path.join(apks_dir, f)) for f in sorted(os.listdir(apks_dir))
                     if f.endswith(".apk")}
        self.overlays = []          # (rank, Apk)
        for part in os.listdir(overlays_dir):
            if part not in PARTITIONS:
                sys.exit(f"{overlays_dir}/{part}: not a partition name")
            for dp, _, fn in os.walk(os.path.join(overlays_dir, part)):
                for f in fn:
                    if f.endswith(".apk"):
                        a = Apk(aapt2, os.path.join(dp, f))
                        self.overlays.append(((PARTITIONS.index(part), a.priority), a))
        self.overlays.sort(key=lambda x: x[0])
        self.ours = (PARTITIONS.index(PARTITION), PRIORITY)

    def layers(self, apk_file, res):
        """Target, then ROM overlays below ours that define res, in order. Stop on one above ours."""
        t = self.apks[apk_file]
        out = [t]
        for rank, o in self.overlays:
            if o.target != t.package or res not in o.res:
                continue
            if rank >= self.ours:
                sys.exit(f"{os.path.basename(o.path)} (rank {rank}) outranks aetherOS' overlays "
                         f"and defines {t.package}:{res}")
            out.append(o)
        return out

    def strings(self, apk_file, name):
        vals = {}
        for a in self.layers(apk_file, "string/" + name):
            vals.update(a.string(name))
        return vals

    def configs(self, apk_file, res):
        cfgs = set()
        for a in self.layers(apk_file, res):
            cfgs |= set(a.res.get(res, {}))
        return cfgs


def escape(v):
    v = v.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if v[:1] in ("@", "?"):
        v = "\\" + v
    return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def manifest(pkg, target, static=True):
    prio = f' android:isStatic="true" android:priority="{PRIORITY}"' if static else ""
    return f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="{pkg}" android:versionCode="{VERSION}" android:versionName="{VERSION}">
    <application android:hasCode="false" />
    <overlay android:targetPackage="{target}"{prio} />
</manifest>
"""


def res_dir(kind, cfg):
    return kind + (f"-{cfg}" if cfg else "")


def link(o, src, out_apk):
    aapt2 = os.path.join(o.build_tools, "aapt2")
    tmp = out_apk + ".d"
    os.makedirs(tmp, exist_ok=True)
    run(aapt2, "compile", "--dir", os.path.join(src, "res"), "-o", f"{tmp}/res.zip")
    run(aapt2, "link", "-o", f"{tmp}/unsigned.apk", "-I", o.android_jar,
        "--manifest", os.path.join(src, "AndroidManifest.xml"),
        "--min-sdk-version", "29", "--target-sdk-version", "37", "-0", "arsc", "-0", "json",
        # Keep a config whose value equals the default one: dropping it would let
        # a lower layer's value for that config win.
        "--no-resource-deduping", f"{tmp}/res.zip")
    run(os.path.join(o.build_tools, "zipalign"), "-f", "-p", "4", f"{tmp}/unsigned.apk", f"{tmp}/aligned.apk")
    run(os.path.join(o.build_tools, "apksigner"), "sign", "--key", o.key, "--cert", o.cert,
        "--v4-signing-enabled", "false", "--out", out_apk, f"{tmp}/aligned.apk")
    shutil.rmtree(tmp)


def write(path, content, mode="w"):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, mode, **({"encoding": "utf-8"} if mode == "w" else {})) as f:
        f.write(content)


def vector(w, h, vw, vh, paths, tint=None):
    t = f'\n    android:tint="{tint}"' if tint else ""
    body = "".join(f'    <path android:fillColor="{c}"\n        android:pathData="{d}" />\n' for c, d in paths)
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{w}dp" android:height="{h}dp"\n'
            f'    android:viewportWidth="{vw}" android:viewportHeight="{vh}"{t}>\n{body}</vector>\n')


def mark_path(box):
    """MARK fitted to box=(x0, y0, x1, y1)."""
    xs, ys = [p[0] for p in MARK], [p[1] for p in MARK]
    s = min((box[2] - box[0]) / (max(xs) - min(xs)), (box[3] - box[1]) / (max(ys) - min(ys)))
    ox = box[0] + ((box[2] - box[0]) - (max(xs) - min(xs)) * s) / 2
    oy = box[1] + ((box[3] - box[1]) - (max(ys) - min(ys)) * s) / 2
    pts = [(ox + (x - min(xs)) * s, oy + (y - min(ys)) * s) for x, y in MARK]
    return "M" + " L".join(f"{x:.2f},{y:.2f}" for x, y in pts) + " Z"


def main():
    ap = argparse.ArgumentParser()
    for a in ("apks", "rom-overlays", "wallpaper", "font", "out", "key", "cert", "build-tools", "android-jar"):
        ap.add_argument("--" + a, required=True)
    o = ap.parse_args()
    aapt2 = os.path.join(o.build_tools, "aapt2")
    os.makedirs(o.out, exist_ok=True)
    work = tempfile.mkdtemp(prefix="aetheros-rro-")
    rom = Rom(aapt2, o.apks, o.rom_overlays)
    report = []
    # files[apk] = {relative res path: (bytes or str)}; strings[apk] = {config: {name: value}}
    files, want = {}, {}

    for apk, rules in STRINGS.items():
        if apk not in rom.apks:
            sys.exit(f"{apk} missing from {o.apks}")
        for name, rule in rules.items():
            vals = rom.strings(apk, name)
            if not vals:
                sys.exit(f"{apk}: string/{name} not found: is this the right build?")
            missing = rom.configs(apk, "string/" + name) - set(vals)
            if missing:
                sys.exit(f"{apk}: string/{name}: could not read the value of {sorted(missing)}")
            n = 0
            for cfg, val in vals.items():
                if PSEUDO.search(cfg):
                    continue
                new = rule(cfg, val)
                if LEFTOVER.search(new) and not new.startswith("https://"):
                    sys.exit(f"{apk}: {name} ({cfg or 'default'}) would still read {new!r}")
                want.setdefault(apk, {}).setdefault(cfg, {})[name] = new
                n += 1
            report.append(f"{rom.apks[apk].package:30s} string/{name:34s} {n:3d} configs")

    def add_file(apk, res, rel_name, content, kinds=None):
        """Put content at every config of res (e.g. drawable/logo), in the target's res kind."""
        kind = res.split("/")[0]
        cfgs = rom.configs(apk, res)
        if not cfgs:
            sys.exit(f"{apk}: {res} not found: is this the right build?")
        for cfg in sorted(cfgs):
            files.setdefault(apk, {})[f"{res_dir(kind, cfg)}/{rel_name}"] = content
        report.append(f"{rom.apks[apk].package:30s} {res:41s} {', '.join(sorted(c or 'default' for c in cfgs))}")

    # Default wallpaper, in every config LineageOS defines it in (incl. its xxhdpi etc.).
    add_file("framework-res.apk", "drawable/default_wallpaper", "default_wallpaper.jpg",
             open(o.wallpaper, "rb").read())

    # Glass shade (see docs/AETHEROS.md, "Glass").
    for night, (fg, bg_lstar) in {"": ("system_accent1_100", 98), "night": ("system_accent1_800", 4)}.items():
        for res, color, alpha, lstar in (("color/shade_panel_fg_color", fg, GLASS["fg"], None),
                                         ("color/shade_panel_bg_color", "system_neutral1_500", GLASS["bg"], bg_lstar)):
            cfgs = rom.configs("framework-res.apk", res)
            cfg = next((c for c in cfgs if (c.startswith("night") if night else not c)), None)
            if cfg is None:
                sys.exit(f"framework-res: {res} has no {night or 'default'} config ({cfgs})")
            extra = f'\n          android:lStar="{lstar}"' if lstar is not None else ""
            glass_xml = (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
                f'    <item android:color="@android:color/{color}"{extra}\n          android:alpha="{alpha}" />\n'
                '</selector>\n')
            files.setdefault("framework-res.apk", {})[f"{res_dir('color', cfg)}/{res.split('/')[1]}.xml"] = glass_xml
            name = res.split('/')[1] + ".xml"
            amoled = files.setdefault(AMOLED_SHADE, {})
            amoled[f"{res_dir('color', cfg)}/{name}"] = glass_xml if not night else (
                '<?xml version="1.0" encoding="utf-8"?>\n'
                '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <item android:color="#ff000000" />\n</selector>\n')
    report.append("android (optional)             color/shade_panel_fg/bg_color           night: #000000 opaque (AMOLED shade)")
    if rom.configs("framework-res.apk", "color/shade_panel_scrim_color") != {""}:
        sys.exit("framework-res: shade_panel_scrim_color configs changed")
    files["framework-res.apk"]["color/shade_panel_scrim_color.xml"] = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
        f'    <item android:color="#ff404040"\n          android:alpha="{GLASS["scrim"]}" />\n</selector>\n')
    report.append(f"android                        color/shade_panel_*  alpha fg {GLASS['fg']}, bg {GLASS['bg']}, scrim {GLASS['scrim']}")

    # Logos: the "aether" wordmark (the font's own outlines) or the mark, in the same
    # size and viewport as LineageOS' drawable, so layouts do not move.
    word = Text(o.font, "aether")
    on_theme = "?android:attr/textColorPrimary"
    for apk, res, w, h, color, margin in (
            ("LineageSetupWizard.apk", "drawable/logo", 512, 260, on_theme, 40),
            ("Updater.apk", "drawable/lineage_mark_tight", 300, 120, "#ffffffff", 8),
            ("LineageParts.apk", "drawable/logo_lineage", 512, 256, on_theme, 40)):
        add_file(apk, res, res.split("/")[1] + ".xml",
                 vector(w, h, w, h, [(color, path_data(word.fit((margin, margin, w - margin, h - margin))))]))
    add_file("LineageParts.apk", "drawable/platlogo_lineage", "platlogo_lineage.xml",
             vector(257, 256, 257, 256, [("#ffffffff", mark_path((48, 48, 209, 208)))]))
    add_file("LineageParts.apk", "drawable/octo_bg_lineage", "octo_bg_lineage.xml",
             '<?xml version="1.0" encoding="utf-8"?>\n'
             '<shape xmlns:android="http://schemas.android.com/apk/res/android">\n'
             '    <gradient android:startColor="#ff1c1c1e" android:endColor="#ff000000"\n'
             '        android:angle="-90" android:type="linear" />\n</shape>\n')
    add_file("platform-res.apk", "drawable/ic_launcher_lineageos", "ic_launcher_lineageos.xml",
             vector(24, 24, 24, 24, [(on_theme, mark_path((3, 3, 21, 21)))]))
    add_file("Twelve.apk", "drawable/ic_lineage_library", "ic_lineage_library.xml",
             vector(24, 24, 24, 24, [("@android:color/white", mark_path((3, 3, 21, 21)))], tint="#ff000000"))

    # App icons.
    for apk, (icon, resources) in APP_ICONS.items():
        if apk not in rom.apks:
            sys.exit(f"{apk} missing from {o.apks}")
        if rom.configs(apk, f"drawable/{ICON_RES}"):
            sys.exit(f"{apk} already has drawable/{ICON_RES}")
        data = open(os.path.join(ICONS_DIR, icon + ".webp"), "rb").read()
        files.setdefault(apk, {})[f"drawable-nodpi/{ICON_RES}.webp"] = data
        for r in resources:
            add_file(apk, r, r.split("/")[1] + ".xml", ADAPTIVE_ICON)

    # Setup wizard welcome animation (Lottie, played in a loop by the welcome screen).
    import json
    # Welcome animation: light-theme colours by default, white in night mode.
    lottie = {"raw": json.dumps(welcome_lottie.build(o.font, dark=False), separators=(",", ":")),
              "raw-night-v8": json.dumps(welcome_lottie.build(o.font, dark=True), separators=(",", ":"))}
    add_file("LineageSetupWizard.apk", "raw/lottie_welcome", "lottie_welcome.json", lottie["raw"])
    files["LineageSetupWizard.apk"]["raw-night/lottie_welcome.json"] = lottie["raw-night-v8"]
    # Setup wizard background in dark mode: pure black (AMOLED) instead of the
    # dark grey neutral1_900; light mode keeps its neutral1_50.
    res = "color/sud_system_background_surface"
    if rom.configs("LineageSetupWizard.apk", res) != {"", "night"}:
        sys.exit(f"LineageSetupWizard: {res} configs changed: {rom.configs('LineageSetupWizard.apk', res)}")
    for d, col in (("color", "@android:color/system_neutral1_50"), ("color-night", "#ff000000")):
        files["LineageSetupWizard.apk"][f"{d}/sud_system_background_surface.xml"] = (
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
            f'    <item android:color="{col}" />\n</selector>\n')
    report.append("org.lineageos.setupwizard      color/sud_system_background_surface      night: #000000 (AMOLED)")
    report.append("org.lineageos.setupwizard      raw/lottie_welcome                        night (white)")

    # Quick Settings tile shapes.
    body = ""
    for n, v in SYSUI_DIMENS.items():
        if rom.configs("SystemUI.apk", "dimen/" + n) != {""}:
            sys.exit(f"SystemUI: dimen/{n} configs changed: {rom.configs('SystemUI.apk', 'dimen/' + n)}")
        body += f'    <dimen name="{n}">{v}</dimen>\n'
    files.setdefault("SystemUI.apk", {})["values/aetheros_dimens.xml"] = (
        f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}</resources>\n')
    report.append("com.android.systemui           dimen/common_tile_default_*_radius        round tiles and icons")
    report.append("com.android.systemui           dimen/notification_*                      round cards, 8 dp apart")
    report.append("com.android.systemui           dimen/volume_dialog_*                     wider pill slider")

    # AMOLED dark mode in Settings and the apps that use SettingsLib's colours.
    fw_ids = {}
    for line in run(aapt2, "dump", "resources", rom.apks["framework-res.apk"].path).splitlines():
        m = re.match(r"\s+resource 0x(0106[0-9a-f]{4}) color/(\S+)", line)
        if m:
            fw_ids["@0x" + m.group(1)] = "@android:color/" + m.group(2)
    for apk in AMOLED_APPS:
        day, night = "", ""
        for col in AMOLED_COLORS:
            res = "color/settingslib_materialColor" + col
            vals = {}
            for layer in rom.layers(apk, res):
                vals.update(layer.res.get(res, {}))
            if set(vals) != {"", "night"} or vals[""] not in fw_ids:
                sys.exit(f"{apk}: {res} is {vals}: expected a framework colour by day and one at night")
            day += f'    <color name="settingslib_materialColor{col}">{PAGE_DAY}</color>\n'
            night += f'    <color name="settingslib_materialColor{col}">#ff000000</color>\n'
        if set(rom.configs(apk, "color/settingslib_materialColorSurfaceBright")) != {"", "night"}:
            sys.exit(f"{apk}: settingslib_materialColorSurfaceBright: expected a day and a night value")
        day += f'    <color name="settingslib_materialColorSurfaceBright">{CARD_DAY}</color>\n'
        night += f'    <color name="settingslib_materialColorSurfaceBright">{CARD_NIGHT}</color>\n'
        files.setdefault(apk, {})["values/aetheros_amoled.xml"] = (
            f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{day}</resources>\n')
        files[apk]["values-night/aetheros_amoled.xml"] = (
            f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{night}</resources>\n')
        report.append(f"{rom.apks[apk].package:30s} color/settingslib_materialColor* grey/white; night black (AMOLED)")

    # Frosted glass surfaces of SystemUI (framework aliases).
    day, night = "", ""
    for name, (d, n) in SURFACE_EFFECT.items():
        if set(rom.configs("framework-res.apk", "color/" + name)) != {"", "night"}:
            sys.exit(f"framework-res.apk: color/{name}: expected a day and a night value")
        day += f'    <color name="{name}">{d}</color>\n'
        night += f'    <color name="{name}">{n}</color>\n'
    files.setdefault("framework-res.apk", {})["values/aetheros_surface_effect.xml"] = (
        f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{day}</resources>\n')
    files["framework-res.apk"]["values-night/aetheros_surface_effect.xml"] = (
        f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{night}</resources>\n')
    report.append("android                        color/customColorSurfaceEffect0..3        frosted glass")

    # LineageOS' teal -> the accent colour.
    for apk, cols in ACCENT_COLORS.items():
        day, night = "", ""
        for name, (d, n) in cols.items():
            if not rom.configs(apk, "color/" + name):
                sys.exit(f"{apk}: color/{name} not found: is this the right build?")
            day += f'    <color name="{name}">{d}</color>\n'
            night += f'    <color name="{name}">{n}</color>\n'
        files.setdefault(apk, {})["values/aetheros_accent.xml"] = (
            f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{day}</resources>\n')
        files[apk]["values-night/aetheros_accent.xml"] = (
            f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{night}</resources>\n')
        report.append(f"{rom.apks[apk].package:30s} {', '.join('color/' + c for c in cols)[:41]:41s} accent")

    # Lock screen shortcuts.
    for res in ("array/config_keyguardQuickAffordanceDefaults", "bool/custom_lockscreen_shortcuts_enabled"):
        if not rom.configs("SystemUI.apk", res):
            sys.exit(f"SystemUI.apk: {res} not found: is this the right build?")
    items = "".join(f"        <item>{i}</item>\n" for i in LOCK_SHORTCUTS)
    files.setdefault("SystemUI.apk", {})["values/aetheros_lockscreen.xml"] = (
        '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
        f'    <string-array name="config_keyguardQuickAffordanceDefaults">\n{items}    </string-array>\n'
        '    <bool name="custom_lockscreen_shortcuts_enabled">true</bool>\n</resources>\n')
    report.append("com.android.systemui           array/config_keyguardQuickAffordanceDefaults flashlight, camera")

    # Lock screen clock size, long press to the picker.
    for n, cfgs in CLOCK_DIMENS.items():
        if rom.configs("SystemUI.apk", "dimen/" + n) != set(cfgs):
            sys.exit(f"SystemUI: dimen/{n} configs are {rom.configs('SystemUI.apk', 'dimen/' + n)}, "
                     f"expected {sorted(cfgs)}")
        for cfg, v in cfgs.items():
            d = res_dir("values", cfg)
            prev = files["SystemUI.apk"].get(f"{d}/aetheros_clock.xml", "")
            files["SystemUI.apk"][f"{d}/aetheros_clock.xml"] = prev + f'    <dimen name="{n}">{v}</dimen>\n'
    for res in ("bool/long_press_keyguard_customize_lockscreen_enabled", "string/config_wallpaperPickerPackage"):
        if rom.configs("SystemUI.apk", res) != {""}:
            sys.exit(f"SystemUI.apk: {res} not found or changed: is this the right build?")
    files["SystemUI.apk"]["values/aetheros_clock.xml"] += (
        '    <bool name="long_press_keyguard_customize_lockscreen_enabled">true</bool>\n'
        f'    <string name="config_wallpaperPickerPackage" translatable="false">{WALLPAPER_PICKER}</string>\n')
    res = "dimen/qqs_expand_clock_scale"
    vals = {}
    for layer in rom.layers("SystemUI.apk", res):
        vals.update(layer.res.get(res, {}))
    if vals != {"": HEADER_CLOCK_SCALE[0]}:
        sys.exit(f"SystemUI.apk: {res} is {vals}, this was written for {HEADER_CLOCK_SCALE[0]}")
    files["SystemUI.apk"]["values/aetheros_clock.xml"] += (
        f'    <item name="qqs_expand_clock_scale" type="dimen" format="float">{HEADER_CLOCK_SCALE[1]}</item>\n')
    for rel in [r for r in files["SystemUI.apk"] if r.endswith("/aetheros_clock.xml")]:
        files["SystemUI.apk"][rel] = ('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                                      + files["SystemUI.apk"][rel] + '</resources>\n')
    report.append("com.android.systemui           dimen/large,small_clock_text_size          larger clock")
    report.append("com.android.systemui           long press on the lock screen             aetherOS picker")
    report.append(f"com.android.systemui           dimen/qqs_expand_clock_scale              shade clock x{HEADER_CLOCK_SCALE[1]}")

    # Build one overlay per target.
    built = []
    for apk in sorted(set(want) | set(files)):
        short = "amoledShade" if apk == AMOLED_SHADE else SHORT[apk]
        target = rom.apks["framework-res.apk" if apk == AMOLED_SHADE else apk].package
        src = os.path.join(work, short)
        for cfg, vals in want.get(apk, {}).items():
            body = "".join(f'    <string name="{n}">{escape(v)}</string>\n' for n, v in sorted(vals.items()))
            write(os.path.join(src, "res", res_dir("values", cfg), "strings.xml"),
                  f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}</resources>\n')
        for rel, content in files.get(apk, {}).items():
            write(os.path.join(src, "res", rel), content, "wb" if isinstance(content, bytes) else "w")
        write(os.path.join(src, "AndroidManifest.xml"),
              manifest(f"dev.aetheros.overlay.{short}", target, static=apk != AMOLED_SHADE))
        out_apk = os.path.join(o.out, f"AetherOS{short[0].upper() + short[1:]}Overlay.apk")
        link(o, src, out_apk)
        built.append(out_apk)

        # Read back: every string exactly as meant, every file in every config.
        got = Apk(aapt2, out_apk)
        for cfg, vals in want.get(apk, {}).items():
            for n, v in vals.items():
                if got.string(n).get(cfg) != v:
                    sys.exit(f"{out_apk}: {n} ({cfg}) is {got.string(n).get(cfg)!r}, expected {v!r}")
        for rel in files.get(apk, {}):
            kind_cfg, fname = rel.split("/")
            kind, _, cfg = kind_cfg.partition("-")
            if kind == "values":         # a values file: its resources are checked below
                continue
            res = f"{kind}/{os.path.splitext(fname)[0]}"
            gcfgs = {re.sub(r"-v\d+$", "", c) for c in got.res.get(res, {})}
            if cfg not in gcfgs and not any(c.startswith(cfg) for c in gcfgs):
                sys.exit(f"{out_apk}: {res} has no {cfg or 'default'} config ({sorted(gcfgs)})")
        if apk == "SystemUI.apk":
            for n, v in SYSUI_DIMENS.items():
                if got.res.get("dimen/" + n) != {"": f"{float(v[:-2]):.6f}dp"}:
                    sys.exit(f"{out_apk}: dimen/{n} reads back as {got.res.get('dimen/' + n)}")
        if apk in ACCENT_COLORS:
            for name in ACCENT_COLORS[apk]:
                if set(got.res.get("color/" + name, {})) != {"", "night"}:
                    sys.exit(f"{out_apk}: color/{name} reads back as {got.res.get('color/' + name)}")
        if apk == "SystemUI.apk":
            if got.res.get("bool/custom_lockscreen_shortcuts_enabled") != {"": "true"}:
                sys.exit(f"{out_apk}: custom_lockscreen_shortcuts_enabled reads back as "
                         f"{got.res.get('bool/custom_lockscreen_shortcuts_enabled')}")
            if "array/config_keyguardQuickAffordanceDefaults" not in got.res:
                sys.exit(f"{out_apk}: config_keyguardQuickAffordanceDefaults missing")
            for n, cfgs in CLOCK_DIMENS.items():
                r = {re.sub(r"-v\d+$", "", c): v for c, v in got.res.get("dimen/" + n, {}).items()}
                if r != {c: f"{float(v[:-2]):.6f}dp" for c, v in cfgs.items()}:
                    sys.exit(f"{out_apk}: dimen/{n} reads back as {got.res.get('dimen/' + n)}")
            if got.res.get("bool/long_press_keyguard_customize_lockscreen_enabled") != {"": "true"}:
                sys.exit(f"{out_apk}: long_press_keyguard_customize_lockscreen_enabled reads back wrong")
            if got.string("config_wallpaperPickerPackage").get("") != WALLPAPER_PICKER:
                sys.exit(f"{out_apk}: config_wallpaperPickerPackage reads back as "
                         f"{got.string('config_wallpaperPickerPackage')}")
        if apk in AMOLED_APPS:
            for col in AMOLED_COLORS:
                r = got.res.get("color/settingslib_materialColor" + col, {})
                if r != {"": PAGE_DAY, "night": "#ff000000"}:
                    sys.exit(f"{out_apk}: settingslib_materialColor{col} reads back as {r}")
            r = got.res.get("color/settingslib_materialColorSurfaceBright", {})
            if r != {"": CARD_DAY, "night": CARD_NIGHT}:
                sys.exit(f"{out_apk}: settingslib_materialColorSurfaceBright reads back as {r}")
        if apk == "framework-res.apk":
            for name, (d, n) in SURFACE_EFFECT.items():
                r = got.res.get("color/" + name, {})
                if r != {"": d, "night": n}:
                    sys.exit(f"{out_apk}: color/{name} reads back as {r}")
        if got.target != target:
            sys.exit(f"{out_apk}: targets {got.target}")
        if apk == "LineageSetupWizard.apk":
            for d, want_json in lottie.items():
                data = subprocess.run(["unzip", "-p", out_apk, f"res/{d}/lottie_welcome.json"],
                                      capture_output=True, check=True).stdout.decode()
                if data != want_json:
                    sys.exit(f"{out_apk}: {d}/lottie_welcome.json does not read back")
        wall = files.get(apk, {})
        for rel, content in wall.items():
            if isinstance(content, bytes):
                path = next(p for p in subprocess.run(["unzip", "-Z1", out_apk], capture_output=True, text=True,
                                                     check=True).stdout.split()
                            if p.endswith("/" + rel.split("/")[1]) and p.split("/")[1].startswith(rel.split("/")[0]))
                if subprocess.run(["unzip", "-p", out_apk, path], capture_output=True, check=True).stdout != content:
                    sys.exit(f"{out_apk}: {path} does not read back")

    shutil.rmtree(work)
    print("\n".join(report))
    print("\n".join(os.path.basename(b) for b in built))


if __name__ == "__main__":
    main()
