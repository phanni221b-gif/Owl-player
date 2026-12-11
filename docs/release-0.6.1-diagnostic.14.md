# Owl 0.6.1-diagnostic.14

Diagnostic build.

- The library now opens as a folder tree. The first screen lists the folders directly inside each storage (for example Movies, Download, the SSD's own folders). A folder that has video folders below it shows "하위 폴더 N개 · M 비디오"; tapping it goes one level down. Inside, the folder's own videos come first, then its subfolders.
- The bar above the grid shows the current path; its arrow or the Back button goes up one level. Changing the storage scope returns to the top level. The level is kept across rotation.
- Directory chains without videos are collapsed (e.g. `Shows / 2024`), so a tap never opens a screen with a single entry. A folder with nothing below it opens directly, as before.
- Folders that group other folders cannot be selected; select, delete, move and rename work on real video folders exactly as before. Unseen badges on a grouping folder count all videos below it.
- Sort menu: "모든 폴더 한 번에 보기" returns to the previous flat list; "하위 폴더로 나눠 보기" switches back. The choice is remembered.
- Verified: tree building unit tests (`FolderTreeTest`). Still to verify on the device: navigation feel on internal storage and an SSD, Back behaviour, rotation, and the tree after delete/move/rename.

Includes everything in 0.6.1-diagnostic.13.
