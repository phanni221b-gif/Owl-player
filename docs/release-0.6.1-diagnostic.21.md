# Owl 0.6.1-diagnostic.21

Diagnostic build. 다른 앱(예: Adownloader)에서 영상을 열었을 때 뒤로가기가 그 앱으로 돌아가도록 고쳤습니다.

- 이전: 외부 앱이 `ACTION_VIEW`로 영상을 열면 플레이어가 Owl의 폴더 목록 위(Owl 작업)에 떠서, 뒤로가기를 누르면 Owl 폴더 목록이 나왔습니다.
- 변경: 외부에서 연 영상은 새 `ExternalPlayerActivity`(standard launchMode)로 엽니다. 폴더 목록을 거치지 않고 호출한 앱의 작업 안에 플레이어 화면만 뜨며, 뒤로가기는 `finish()`로 닫혀 호출한 앱으로 돌아갑니다. 공유(SEND)로 연 경우도 같습니다.
- Owl 안에서 폴더 목록으로 재생하는 동작은 그대로입니다(`MPVActivity`, singleTask).
- 외부 재생과 앱 내 재생이 동시에 생기면 mpv는 하나뿐이라 이전 플레이어가 재생 위치를 저장하고 닫힌 뒤 새 플레이어가 시작합니다.
- 외부에서 연 영상을 백그라운드 재생 중일 때 알림을 누르면 그 영상을 연 앱의 화면(플레이어)으로 돌아갑니다 (`REORDER_TASKS` 권한 추가).
- 검증: CI 빌드·단위 테스트·lint. 기기에서 확인할 것 (미검증): Adownloader에서 영상 열기 → 뒤로가기 시 Adownloader로 돌아가는지, Owl 폴더 목록에서 재생 → 뒤로가기 시 폴더 목록으로 돌아가는지.

Includes everything in 0.6.1-diagnostic.20.
