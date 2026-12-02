#!/usr/bin/env python3
"""Prepare an experimental CinemaHall host on the pinned original Nuvio runtime.

The original Nuvio player, Hilt graph, native libraries and dependencies remain
unchanged. This is separate from the existing Lampa/TorrServer APK workflow.
"""
import argparse
import json
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
PINS = json.loads((HERE / "upstream.json").read_text())


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f"Upstream anchor changed: {old[:120]!r}")
    return text.replace(old, new, 1)


def check_revision(path, expected):
    actual = subprocess.check_output(["git", "-C", str(path), "rev-parse", "HEAD"], text=True).strip()
    if actual != expected:
        raise ValueError(f"{path}: expected {expected}, got {actual}")


def patch_nav(text):
    start = "        rootComposable(Screen.Home.route) {"
    end = "        composable(\n            route = Screen.Detail.route,"
    if text.count(start) != 1 or text.count(end) != 1:
        raise ValueError("Home route anchors changed")
    a, b = text.index(start), text.index(end)
    if a >= b:
        raise ValueError("Unexpected Home route order")
    text = text[:a] + """        composable(Screen.Home.route) {
            CinemaHallWebScreen(cinemaHallWebSession)
        }

""" + text[b:]
    anchor = "    val playbackAvailability = LocalPlaybackAvailability.current\n    val context = LocalContext.current"
    text = replace_once(text, anchor, anchor + """
    val cinemaHallWebSession = androidx.compose.runtime.remember(navController, context) {
        CinemaHallWebSession(context) { route ->
            if (navController.currentDestination?.route != Screen.Home.route) false
            else {
                navController.navigate(route)
                true
            }
        }
    }
    androidx.compose.runtime.DisposableEffect(cinemaHallWebSession) {
        onDispose { cinemaHallWebSession.destroy() }
    }""")
    # Keep the exact PlayerScreen and lifecycle; intercept only navigation back
    # to the web catalog on a request launched directly from the Home route.
    for anchor, label in [
        ("onBackPress = { currentVideoId, currentSeason, currentEpisode, autoPlayEnabled, playbackCompleted ->", "cinemaHallBack"),
        ("onPlaybackEnded = { nextVideoId, nextSeason, nextEpisode, exitReason ->", "cinemaHallEnded"),
        ("onPlaybackErrorBack = {", "cinemaHallError"),
    ]:
        original = anchor
        labelled = anchor.replace("= {", f"= {label}@{{")
        text = replace_once(text, original, labelled + f"""
                    if (navController.previousBackStackEntry?.destination?.route == Screen.Home.route) {{
                        navController.popBackStack()
                        return@{label}
                    }}""")
    return text


def patch_plugin(text):
    anchor = "    function beginPlayback(s, candidates, back, resolved, nativeReady) {"
    text = replace_once(text, anchor, anchor + """
        if (root.CinemaHallPlayer) {
            if (s.serial && !s.target) { notify('Выбери серию'); back(); return; }
            function nativeCandidate(c) {
                var trackers = [];
                (c.links || []).forEach(function (link) {
                    if (!/^magnet:/i.test(link)) return;
                    link.slice(link.indexOf('?') + 1).split('&').forEach(function (part) {
                        if (!/^tr=/i.test(part)) return;
                        try { trackers.push(decodeURIComponent(part.slice(3))); } catch (_) {}
                    });
                });
                return {infoHash:c.hash.slice(5),streamName:String(c.title || '').slice(0,250),
                    description:('Seeds: ' + (c.seeds || 0) + ' · ' + (c.trackers || []).join(', ')).slice(0,250),
                    trackers:unique(trackers).filter(function(t) { return t.length <= 256; }).slice(0,5)};
            }
            var choices = candidates.filter(function (c) { return /^btih:[a-f0-9]{40}$/i.test(c.hash || ''); }).slice(0,12).map(nativeCandidate);
            if (!choices.length) { notify('Нет источника с подтверждённым v1 info-hash'); back(); return; }
            var candidate = choices[0];
            var id = s.movie.imdb_id || (s.movie.id != null ? 'tmdb:' + s.movie.id : null);
            if (!id) { notify('У карточки нет идентификатора'); back(); return; }
            var target = s.serial ? s.target : null;
            var videoId = target ? id + ':' + target.season + ':' + target.episode : id;
            api.nativeReply = function (reply) {
                if (!reply.ok) { notify(reply.error || 'Плеер не запустился'); back(); }
                else L.Favorite.add('history', s.movie, 100);
            };
            closeLoading();
            root.CinemaHallPlayer.postMessage(JSON.stringify({
                action:'play', title:s.movie.title || s.movie.name || s.query,
                contentType:target ? 'series' : 'movie', contentId:id, videoId:videoId,
                season:target ? target.season : null, episode:target ? target.episode : null,
                catalogKey:cardKey(s.movie),
                infoHash:candidate.infoHash, streamName:candidate.streamName,
                sourceDescription:candidate.description, trackers:candidate.trackers,
                automatic:!!s.nativeAutomatic, candidates:choices
            }));
            return;
        }""")
    text = replace_once(text, "    function automatic(s) {", "    function automatic(s) {\n        s.nativeAutomatic = true;")
    text = replace_once(text, "closeLoading(); beginPlayback(s, items.slice().sort(rank)", "s.nativeAutomatic = false; closeLoading(); beginPlayback(s, items.slice().sort(rank)")
    # Only the native preview uses this setting; leave ordinary Lampa intact.
    anchor = "        if (root.CinemaHallNative) {\n            $('body').addClass('ch-native');"
    text = replace_once(text, anchor, """        if (root.CinemaHallPlayer) {
            root.CinemaHallApplyProgress = function (items) {
                var all = L.Storage.get('ch_resume',{}), changed = false;
                Object.keys(items || {}).forEach(function (key) {
                    var p = items[key];
                    if (!p || typeof p.time !== 'number' || typeof p.duration !== 'number' || p.duration <= 0) return;
                    if (!all[key] || Number(p.updated) > Number(all[key].updated || 0)) {
                        all[key] = {season:p.season,episode:p.episode,time:p.time,duration:p.duration,completed:!!p.completed,updated:p.updated};
                        changed = true;
                    }
                });
                var keys = Object.keys(all).sort(function(a,b) { return (all[b].updated || 0) - (all[a].updated || 0); });
                keys.slice(100).forEach(function(key) { delete all[key]; changed = true; });
                if (changed) L.Storage.set('ch_resume',all);
            };
            root.CinemaHallPlayer.onmessage = function (event) {
                try {
                    var reply = JSON.parse(event.data);
                    if (reply.action === 'progress') { if (reply.ok) root.CinemaHallApplyProgress(reply.items); return; }
                    var cb = api.nativeReply; api.nativeReply = null;
                    if (cb) cb(reply);
                    else if (!reply.ok) notify(reply.error || 'Ошибка нативного плеера');
                } catch (_) { notify('Ошибка ответа нативного плеера'); }
            };
            root.CinemaHallPlayer.postMessage(JSON.stringify({action:'progress'}));
            L.Storage.set('ch_replace_watch',true);
            L.Storage.set('ch_start_home',true);
            L.SettingsApi.addParam({component:'ch_streams',param:{name:'ch_native_player_settings',type:'button'},field:{name:'Настройки плеера Nuvio'},onChange:function () {
                root.CinemaHallPlayer.postMessage(JSON.stringify({action:'settings'}));
            }});
        }
""" + anchor)
    return text


def prepare(nuvio, web):
    check_revision(nuvio, PINS["revision"])
    check_revision(web, PINS["web"]["revision"])
    app = nuvio / "app"
    source = app / "src/main/java/com/nuvio/tv"
    nav = source / "ui/navigation"
    host = nav / "NuvioNavHost.kt"
    host.write_text(patch_nav(host.read_text()))
    for name in ("CinemaHallWebSession.kt", "CinemaHallPlaybackRequest.kt", "CinemaHallProgress.kt", "CinemaHallSources.kt"):
        shutil.copyfile(HERE / name, nav / name)
    torrent = source / "core/torrent"
    shutil.copyfile(HERE / "CinemaHallEpisodeSelector.kt", torrent / "CinemaHallEpisodeSelector.kt")
    test_dir = app / "src/test/java/com/nuvio/tv/core/torrent"
    shutil.copyfile(HERE / "CinemaHallEpisodeSelectorTest.kt", test_dir / "CinemaHallEpisodeSelectorTest.kt")
    service = torrent / "TorrentService.kt"
    text = service.read_text()
    text = replace_once(text, "trackers: List<String> = emptyList()\n    ): String = withContext(Dispatchers.IO)", "trackers: List<String> = emptyList(),\n        episodeTarget: Pair<Int, Int>? = null\n    ): String = withContext(Dispatchers.IO)")
    text = replace_once(text, "startStreamLocked(infoHash, fileIdx, filename, trackers)", "startStreamLocked(infoHash, fileIdx, filename, trackers, episodeTarget)")
    text = replace_once(text, "trackers: List<String>\n    ): String {", "trackers: List<String>,\n        episodeTarget: Pair<Int, Int>?\n    ): String {")
    text = replace_once(text, 'phase.set("prepare_stream")', '''phase.set("prepare_stream")
            val resolvedFileIndex = if (episodeTarget != null && fileIdx == null && filename == null) {
                val files = resolvedEngine.files(torrentId).filterNot { it.pathTruncated }
                CinemaHallEpisodeSelector.select(files.map { it.index to it.path }, episodeTarget.first, episodeTarget.second)
                    ?: error("No unique matching episode in this torrent")
            } else fileIdx''')
    text = replace_once(text, "fileIndex = fileIdx,", "fileIndex = resolvedFileIndex,")
    service.write_text(text)
    player = source / "ui/screens/player"
    controller = player / "PlayerRuntimeControllerTorrent.kt"
    text = controller.read_text()
    text = replace_once(text, "return torrentService.startStream(infoHash, fileIdx, effectiveFilename, trackers)", """val target = if (navigationArgs.addonName == "CinemaHall" && contentType == "series") {
        val season = currentSeason
        val episode = currentEpisode
        if (season != null && episode != null) season to episode else null
    } else null
    return torrentService.startStream(infoHash, fileIdx, effectiveFilename, trackers, target)""")
    controller.write_text(text)
    events = player / "PlayerRuntimeControllerPlaybackEvents.kt"
    text = events.read_text()
    text = replace_once(text, "if (position < 1000) return\n\n    val fallbackPercent", """if (position < 1000) return
    if (navigationArgs.addonName == "CinemaHall") {
        com.nuvio.tv.ui.navigation.CinemaHallProgress.record(
            context, currentVideoId, currentSeason, currentEpisode, position, duration, naturalEnd
        )
    }

    val fallbackPercent""")
    events.write_text(text)

    startup = player / "PlayerRuntimeControllerStartup.kt"
    text = startup.read_text()
    text = replace_once(text, """                val localUrl = startTorrentStream(
                    infoHash = infoHash,
                    fileIdx = navigationArgs.fileIdx,
                    filename = navigationArgs.filename,
                    trackers = navigationArgs.torrentTrackers
                )""", """                val localUrl = if (navigationArgs.addonName == "CinemaHall") {
                    prepareCinemaHallInitialTorrent(infoHash)
                } else startTorrentStream(
                    infoHash = infoHash,
                    fileIdx = navigationArgs.fileIdx,
                    filename = navigationArgs.filename,
                    trackers = navigationArgs.torrentTrackers
                )""")
    text = replace_once(text, "playbackIdentity = infoHash\n                )", "playbackIdentity = currentInfoHash ?: infoHash\n                )")
    startup.write_text(text)
    shutil.copyfile(HERE / "CinemaHallTorrentStartup.kt", player / "CinemaHallTorrentStartup.kt")
    streams = player / "PlayerRuntimeControllerStreams.kt"
    text = streams.read_text()
    text = replace_once(text, "internal fun PlayerRuntimeController.loadSourceStreams(forceRefresh: Boolean) {", """internal fun PlayerRuntimeController.loadSourceStreams(forceRefresh: Boolean) {
    if (navigationArgs.addonName == "CinemaHall") {
        val sources = com.nuvio.tv.ui.navigation.CinemaHallSources.forVideo(currentVideoId)?.streams.orEmpty()
        if (sources.isNotEmpty()) {
            sourceFilterFullList = sources
            _uiState.update {
                it.copy(isLoadingSourceStreams = false, sourceStreamsError = null,
                    sourceAllStreams = sources, sourceFilteredStreams = sources,
                    sourceAvailableAddons = listOf("CinemaHall"), sourceSelectedAddonFilter = null,
                    sourceChips = emptyList())
            }
            return
        }
    }""")
    streams.write_text(text)

    activity = source / "MainActivity.kt"
    text = activity.read_text()
    old = "val showSidebar = currentRoute in rootRoutes"
    if text.count(old) != 2:
        raise ValueError("Sidebar anchors changed")
    activity.write_text(text.replace(old, old + " && currentRoute != Screen.Home.route"))

    gradle = app / "build.gradle.kts"
    text = gradle.read_text()
    text = replace_once(text, '    implementation(libs.androidx.tv.material)', '    implementation("androidx.webkit:webkit:1.12.1")\n    implementation(libs.androidx.tv.material)')
    text = replace_once(text, 'variant.applicationId.set(if (isPlaystore) "com.nuvio.appdebug" else "com.nuviodebug.com")', 'variant.applicationId.set(if (isPlaystore) "com.nuvio.appdebug" else "ru.cinemahall.nuvio.preview")')
    gradle.write_text(text)

    assets = app / "src/main/assets/lampa"
    assets.mkdir(parents=True, exist_ok=True)
    for name in ["app.min.js", "assembly.json", "css", "fonts", "icons", "img", "lang", "sound", "vender", "webos", "index.html", "LICENSE"]:
        src = web / name
        if not src.exists() and name == "sound":
            continue
        if src.is_dir():
            shutil.copytree(src, assets / name, dirs_exist_ok=True)
        else:
            shutil.copyfile(src, assets / name)
    # The pinned compiled Lampa and original CinemaHall plugins are packaged.
    plugin = (ROOT / "cinemahall.js").read_text()
    (assets / "cinemahall.js").write_text(patch_plugin(plugin))
    shutil.copyfile(ROOT / "cinemahall-look.js", assets / "cinemahall-look.js")
    index = assets / "index.html"
    html = index.read_text()
    html = replace_once(html, "window.youtube_lazy_load = true", """window.youtube_lazy_load = true;
        window.lampa_settings = {account_use:false,account_sync:false,socket_use:false,services:false,feed:false,youtube:false,plugins_store:false,plugins_use:true,disable_features:{reactions:true,discuss:true,ai:true,subscribe:true,ads:true,remote_configuration:true}};""")
    html = replace_once(html, "putScript('app.min.js?v=' + cache_version, function () {})", "putScript('app.min.js?v=' + cache_version, function () { putScript('cinemahall.js', function () { putScript('cinemahall-look.js', function () {}) }) })")
    index.write_text(html)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--nuvio", type=Path, required=True)
    parser.add_argument("--web", type=Path, required=True)
    args = parser.parse_args()
    prepare(args.nuvio, args.web)
    print("Native Nuvio preview prepared; compilation and device tests are required.")
