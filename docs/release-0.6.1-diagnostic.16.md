# Owl 0.6.1-diagnostic.16

Diagnostic build. ArtCNN을 시험하는 빌드입니다.

- 설정 > AI Max 아래에 **AI Max 모델** 선택이 추가되었습니다.
  - `FSRCNNX 16 (기존)`: 지금까지의 AI Max입니다.
  - `ArtCNN 부드럽게 (DN)`: 노이즈를 줄이면서 약간 부드럽게 2배 확대합니다. 압축이 심한 저화질 영상에 먼저 권합니다.
  - `ArtCNN 선명 (DS)`: 노이즈를 줄이면서 선명하게 2배 확대합니다.
- ArtCNN은 MIT 라이선스입니다(https://github.com/Artoriuz/ArtCNN, 커밋 0837e53). 원본은 컴퓨트 셰이더만 제공하는데, libplacebo는 OpenGL ES에서 컴퓨트 셰이더를 지원하지 않아 안드로이드에서는 그대로 돌릴 수 없습니다. 그래서 같은 가중치·구조·패딩·활성화로 일반(프래그먼트) 셰이더로 다시 만들었습니다(`tools/make_owl_artcnn.py`). FSRCNNX와 같은 방식으로 밝기만 AI로 확대하고 색은 유지합니다.
- 렌더 확인: 네이티브 렌더 패스 확인에 `Owl ArtCNN RGB reconstruction`(art=1)을 추가했습니다. 배지는 이 패스가 확인돼야만 `AI Max · ArtCNN 부드럽게 작동 중`으로 표시되고, 그 전이나 실패 시에는 Ultra 대체로 표시됩니다. 이 때문에 보호 파일 `event.cpp`, `render_pass_stats.h`의 SHA-256을 갱신했습니다.
- 이 환경에서 확인한 것: 데스크톱 Mesa GL에서 원본 ArtCNN(컴퓨트)과 Owl 버전의 출력 차이 평균 0.03(셰이더 없음과의 차이 0.65), Mesa OpenGL ES 3.2에서 DN·DS 모두 컴파일·렌더(30패스) 확인, GLSL ES 300/310/320 컴파일, 단위 테스트.
- 기기에서 확인할 것 (미검증): Fold8에서 배지가 `작동 중`이 되는지, 길게 눌러 비교했을 때 노이즈 차이가 보이는지, 잔렉이 있는지. ArtCNN은 주로 애니메이션으로 학습된 모델이라 실사 영상 효과는 직접 비교가 필요합니다. 끊김이 있으면 Ultra를 쓰세요.

Includes everything in 0.6.1-diagnostic.15.
