# Owl 0.6.1-diagnostic.17

Diagnostic build.

- Moving files and folders has a new destination screen that browses like the library: storage list, then folders only. The path is shown as breadcrumbs at the top (tap any part to jump back), the up arrow or Back goes one level up, and a large "이 폴더로 이동" button at the bottom moves the selection into the folder you are looking at.
- A "새 폴더" button creates a folder at the current location and enters it.
- The button is disabled, with the reason on it, when the selection is already in that folder ("지금 있는 위치") or when a folder would be moved into itself.
- The screen opens at the last folder you moved to; otherwise next to the selection.
- Selected folders and videos now show a check mark, in addition to the orange outline.
- Move itself (file operations and protected-folder rules) is unchanged.
- Verified: `MoveDestinationRulesTest` and `FolderTreeTest` unit tests. Still to verify on the device: browsing internal storage and an SSD, breadcrumbs, new folder on exFAT, rotation, and the check marks.

Includes everything in 0.6.1-diagnostic.16 (upscaling badge, AI/Ultra compare, ArtCNN models).
