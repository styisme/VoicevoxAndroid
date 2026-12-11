# 라이선스 적용 범위

**한국어** · [简体中文](LICENSE-SCOPE.md) · [繁體中文](LICENSE-SCOPE.zh-TW.md) · [English](LICENSE-SCOPE.en.md) · [日本語](LICENSE-SCOPE.ja.md)

APK 하나에 출처가 다른 네 가지 내용이 들어 있습니다: 이 프로젝트의 코드, VOICEVOX CORE의 바이너리, VOICEVOX의 음성 모델,
Open JTalk 사전. 이들은 **같은 라이선스가 아니며**, 이 문서는 그 경계를 분명히 해서 "이 프로젝트는 MIT"가
"오디오를 마음대로 상업적으로 써도 된다"로 잘못 읽히지 않게 합니다.

각 약관 원문은 [`licenses/`](./licenses/)에, 구성 요소별 설명은 [THIRD-PARTY-NOTICES.ko.md](./THIRD-PARTY-NOTICES.ko.md)에 있습니다.
일본어 약관을 읽기 어렵다면 각 원문 옆에 중국어·영어 참고 번역이 있고 색인은 [licenses/README.md](./licenses/README.md)에 있습니다.
번역은 이해를 돕기 위한 것이며 효력은 원문을 따릅니다.

## 1. 이 저장소의 코드

MIT이며 [LICENSE](./LICENSE)를 따릅니다(중국어 참고 번역: [LICENSE.zh-CN.md](./LICENSE.zh-CN.md), 영어 원문이 우선). 적용 대상:

- `app/src/main/java/com/styisme/voicevoxport/**`(Kotlin 소스)
- `app/src/main/res/**`(레이아웃, 5개 언어 문구, 테마)
- `*.gradle.kts`, `gradle/`, `tools/`
- `README*`, `docs/`, 이 문서와 그 밖의 문서

저작권과 라이선스 고지만 유지하면 자유롭게 사용, 수정, 재배포, 상업적 이용이 가능합니다.

## 2. APK에 함께 배포되는 서드파티 바이너리

| 구성 요소 | 버전 | 적용 약관 | MIT 여부 | 약관 원문 |
| --- | --- | --- | --- | --- |
| `voicevoxcore-android`(`app/libs/*.aar`) | 0.17.1 | MIT, © 2021 Hiroshiba Kazuyuki | 예 | [`licenses/VOICEVOX-CORE-MIT.txt`](./licenses/VOICEVOX-CORE-MIT.txt) |
| `libvoicevox_onnxruntime.so` | 1.17.3 | VOICEVOX ONNX Runtime 이용약관 | **아니오**(MIT ONNX Runtime 기반이지만 VOICEVOX 자체 빌드에 별도 약관이 있음) | [`licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt`](./licenses/VOICEVOX-ONNXRUNTIME-TERMS.txt) |
| Open JTalk 사전(`assets/dict/`) | 1.11.1 | 수정 BSD(3조항), © 2009 나라첨단과학기술대학원대학 | 아니오 | [`licenses/OPEN-JTALK-DIC-COPYING.txt`](./licenses/OPEN-JTALK-DIC-COPYING.txt) |
| 음성 모델 `0.vvm` / `s0.vvm` | 0.17.1 | VOICEVOX 음성 모델 이용약관 + 캐릭터별 약관 | **아니오** | [`licenses/VOICEVOX-VOICE-MODEL-TERMS.txt`](./licenses/VOICEVOX-VOICE-MODEL-TERMS.txt) + [`licenses/ZUNKO-VOICE-TERMS.txt`](./licenses/ZUNKO-VOICE-TERMS.txt) |
| Gson | 2.10.1 | Apache-2.0 | 아니오 | Maven Central 패키지 내 |
| AndroidX / Material Components | — | Apache-2.0 | 아니오 | Google Maven 패키지 내 |
| jump3r(MP3 인코더, `app/libs/jump3r-1.0.5.jar`) | 1.0.5 | **LGPL-2.1**(LAME 3.98.4의 순수 Java 포팅) | **아니오** | [`licenses/JUMP3R-LGPL-2.1.txt`](./licenses/JUMP3R-LGPL-2.1.txt) |

> ONNX Runtime 항목은 자주 틀립니다. 상류 `microsoft/onnxruntime`은 MIT이지만, VOICEVOX 자체 빌드의
> `voicevox_onnxruntime` 배포 페이지에는 자체 "이용약관"이 붙어 있습니다. 둘 다 지켜야 하므로 이 표는 "MIT 아님"으로 적습니다.

## 3. 음성 모델(`.vvm`)로 할 수 있는 것과 없는 것

VOICEVOX 음성 모델 이용약관의 "허락 내용"은 다음을 분명히 허용합니다.

1. 상업·비상업 모두 사용 가능
2. **組み込んで再配布** — 앱에 넣어 재배포하는 것이 허용되므로, 음성 모델을 포함해 APK를 패키징하는 이 저장소의 CI는 위반이 아님
3. 생성한 오디오는 캐릭터별 약관에 따라 사용
4. 오디오 사용권을 타인에게 넘길 때 상대도 제3·4조를 지키게 해야 함

금지: 역컴파일·역설계해 방법을 공개하는 행위, 저작자나 제3자를 해치는 행위, 공서양속에 반하는 행위.

**크레딧 표기는 필수입니다.** 어떤 캐릭터의 음성 모델을 썼다면 오디오를 공개할 때 `VOICEVOX:캐릭터명`을 적어야 합니다.
예: `VOICEVOX:四国めたん`, `VOICEVOX:ずんだもん`, `VOICEVOX:波音リツ`. 캐릭터별 추가 제한(일부 캐릭터의 정치·종교
용도 금지 등)은 약관 원문에 있으며, 앱의 "정보" 화면과 `assets/licenses/voicevox_vvm_TERMS.txt`에 전문이 들어 있습니다.

## 4. 샘플과 변환 산출물

`samples/ustx/*.ustx`는 `tools/make-test-fixtures.py`가 **생성**한 것입니다. 음계, 화음, 멀티트랙, 조율 지점 각각 한 벌이며
음표 위치, 음높이, 가나 가사만 있고 **오디오도, 타인 작품의 멜로디나 가사도 없습니다**. 따라서 코드와 같이 MIT로 배포합니다.

실제 곡을 변환한 프로젝트(원곡 멜로디와 가사 포함, 제3자 저작권과 관련될 수 있음)는 **저장소에 넣지 않으며**
로컬 `.samples-private/`에 둡니다(`.gitignore`에 포함). `tools/ust2ustx.py`로 자신의 `.ust`를 변환할 때도 산출물을 커밋하지 마세요.

## 5. Releases 및 CI 산출물

GitHub Actions가 만드는 APK는 "코드 + 음성 모델 + 사전 + 런타임"의 완전한 패키지입니다.

- 코드 부분은 MIT
- 음성 모델은 VOICEVOX 음성 모델 이용약관(앱과 함께 재배포 허용, 약관과 크레딧 유지 필요)
- 사전은 수정 BSD(COPYING 유지 필요, 패키지의 `assets/dict/COPYING`에 포함)
- 패키지에 `assets/licenses/` 아래 세 약관 원문이 함께 들어 있어 설치 후 "정보" 화면에서 볼 수 있음

이 프로젝트를 상업 제품으로 바꿀 때는 위 3번을 기억하세요. **오디오**의 상업 이용 조건은 캐릭터별 약관을 따르며
이 프로젝트 코드의 MIT와 무관합니다. 약관 사이에 충돌이 있으면 각 권리자가 공개한 원문을 따릅니다.
