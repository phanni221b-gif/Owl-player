# Owl 0.6.1-diagnostic.12

Diagnostic build.

- New: subtitle position and size. Player menu (⋮) → advanced menu → 자막 위치 / 자막 크기. Position 100 is the bottom of the screen; lower values move subtitles up. Size ranges from 0.5x to 1.5x. Both reset buttons return to the default, and the values are kept after the app closes. The buttons only appear when a subtitle track is active.
- Also includes diagnostic.10: long-press multi-select, 전체선택 and permanent delete in storage search results.
- Still to verify on the device: subtitle position/size on the unfolded and cover screens, and the search selection and delete flow.

Includes everything in 0.6.1-diagnostic.10. (diagnostic.10 and .11 were never published: .11 did not compile, and .10 hit a CI network error while downloading the test runtime.)
