# Owl 0.6.1-diagnostic.13

Diagnostic build.

- Subtitles turn on automatically when a video has them: if no track matches the preferred language, the first available track is used. External subtitle files whose name contains the video's name (e.g. `movie.ko.srt`) are loaded too.
- The subtitle button is now an on/off switch: a filled icon means subtitles are showing, a hollow icon means they are off (or the video has none). A tap toggles; turning them back on restores the track that was showing. Long-press still opens the track list.
- Still to verify on the device: auto-enable with embedded and external subtitles, and the icon state after toggling, picking a track and changing videos.

Includes everything in 0.6.1-diagnostic.12.
