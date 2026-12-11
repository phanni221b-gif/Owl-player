# Owl 0.6.1-diagnostic.20

Diagnostic build. Neural / AI Max(FSRCNNX, ArtCNN)의 끊김 감지를 엄격하게 바꿨습니다.

- 이전 기준: 5초 중 3초 이상, 매초 2프레임 넘게 끊길 때만 강등. 짧은 잔렉은 잡지 못했습니다.
- 새 기준 (재생 시작·탐색·비교 직후 2초는 제외):
  - 10초 안에 1프레임 이상 끊긴 초가 2번 생기면, 또는
  - 한 초에 3프레임 이상 끊기면, 또는
  - 한 프레임의 GPU 렌더 시간이 원본 프레임 간격의 60%를 3초 연속 넘으면 (드라이버가 시간 정보를 줄 때만)
  → 바로 **Ultra**로 내립니다. AI Max가 끊기면 Neural을 거치지 않고 바로 Ultra로 갑니다.
- 한 번 끊긴 해상도 구간(예: 480p 이하)은 앱을 다시 시작하거나 화질 설정을 바꿀 때까지 다음 영상부터 Ultra로 바로 시작합니다. 배지에 `Ultra · AI 대체됨 (끊김 감지)`, `(GPU 부담)`, `(앞서 끊김 · 앱 재시작 시 다시 시도)`로 표시됩니다.
- 진단 텍스트의 `performance_fallback` 줄에 이유, 10초 안 끊긴 프레임 수, 프레임당 GPU 시간이 기록됩니다.
- 검증: 단위 테스트(`PerformanceGuardTest`, `QualityBadgeTest`). 기기에서 확인할 것 (미검증): Fold8에서 AI 사용 시 잔렉이 몇 초 안에 사라지고 배지가 Ultra 대체로 바뀌는지, 끊김이 없는 영상에서는 AI가 유지되는지.

Includes everything in 0.6.1-diagnostic.19.
