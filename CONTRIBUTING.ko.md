# 기여 안내

[简体中文](CONTRIBUTING.md) · [繁體中文](CONTRIBUTING.zh-TW.md) · [English](CONTRIBUTING.en.md) · [日本語](CONTRIBUTING.ja.md) · **한국어**

시작하기 전에 이 문서를 읽어 주세요. 이 프로젝트의 어려운 지점은 UI 계층이 아니라 JNI 경계, 모델 라이프사이클,
오디오 타임라인에 있습니다. 이 제약들을 먼저 맞추면 대부분의 재작업을 피할 수 있습니다.

## 개발 환경

| 구성 요소 | 버전 |
| --- | --- |
| JDK | 17(`jvmTarget = 17`, AGP 8.5.2 요구) |
| Gradle | 8.7+(저장소에 wrapper 포함, `./gradlew` 사용) |
| Android SDK | 34(Build-Tools 34.0.0, android-35가 **없어도** 빌드됨) |
| Kotlin | 1.9.24 |
| NDK | 필요 없음 — 네이티브 부분은 전부 공식 AAR / 미리 빌드된 `.so` |

`local.properties`에 `sdk.dir`을 적으며 gitignore 처리되어 있습니다. CI에서는 `ANDROID_HOME`을 씁니다.

## 빌드

가장 짧은 경로(자세한 내용은 [README 「빌드」 절](README.ko.md#빌드)):

```bash
tools/fetch-assets.sh                       # 사전 + 음성 모델 + onnxruntime(약 440 MB)
./gradlew --no-daemon :app:assembleDebug    # 산출물 app/build/outputs/apk/debug/app-<abi>-debug.apk
./gradlew --no-daemon :app:testDebugUnitTest
```

저장소에는 `app/src/main/assets/models/`, `app/src/main/assets/dict/`, `dist/`, 그리고 어떤 APK도 **포함하지 않습니다**.
PR에 올리지 마세요(`.gitignore`가 막고 있습니다).

## 법률 문서는 한 벌만

`LICENSE`, `LICENSE-SCOPE`, `THIRD-PARTY-NOTICES`는 루트의 한 벌만 관리합니다. 빌드 시 `copyLegalDocs`가
`assets/legal/`로 복사해 앱 안 "라이선스 및 크레딧" 화면에 표시합니다. `app/src/main/assets/` 아래에 별도 사본을
만들지 말고, 약관은 루트만 고친 뒤 `tools/check-legal.sh <apk>`로 패키지에 실제로 들어갔는지 확인하세요.

## 문서 언어 규칙

대외 문서는 다섯 개 판으로 유지하며 중국어가 기본 파일 이름입니다.

| 문서 | 简体中文 | 繁體中文 | English | 日本語 | 한국어 |
| --- | --- | --- | --- | --- | --- |
| README | `README.md` | `README.zh-TW.md` | `README.en.md` | `README.ja.md` | `README.ko.md` |
| CHANGELOG | `CHANGELOG.md` | `CHANGELOG.zh-TW.md` | `CHANGELOG.en.md` | `CHANGELOG.ja.md` | `CHANGELOG.ko.md` |
| CONTRIBUTING | `CONTRIBUTING.md` | `CONTRIBUTING.zh-TW.md` | `CONTRIBUTING.en.md` | `CONTRIBUTING.ja.md` | `CONTRIBUTING.ko.md` |
| 라이선스 범위 | `LICENSE-SCOPE.md` | `LICENSE-SCOPE.zh-TW.md` | `LICENSE-SCOPE.en.md` | `LICENSE-SCOPE.ja.md` | `LICENSE-SCOPE.ko.md` |
| 서드파티 구성 요소 | `THIRD-PARTY-NOTICES.md` | `THIRD-PARTY-NOTICES.zh-TW.md` | `THIRD-PARTY-NOTICES.en.md` | `THIRD-PARTY-NOTICES.ja.md` | `THIRD-PARTY-NOTICES.ko.md` |
| 로컬 API | `docs/API.md` | `docs/API.zh-TW.md` | `docs/API.en.md` | `docs/API.ja.md` | `docs/API.ko.md` |
| AI 참여 고지 | `AI_DISCLOSURE.md` | `AI_DISCLOSURE.zh-TW.md` | `AI_DISCLOSURE.en.md` | `AI_DISCLOSURE.ja.md` | `AI_DISCLOSURE.ko.md` |
| AI 개발 규범(채택 사본) | `docs/AI-DEVELOPMENT-GUIDELINES.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |
| 개발 환경 제약 | `docs/DEVELOPMENT-CONSTRAINTS.md` | `.zh-TW.md` | `.en.md` | `.ja.md` | `.ko.md` |

세 가지 강제 규칙:

1. **하나를 고치면 다섯 개를 고친다**: 한 언어만 고친 변경은 미완성 PR로 봅니다. CI의 `Check docs in five languages`이 구조 문제를 직접 실패로 처리합니다.
2. **상단 전환 줄**: 1단계 제목 바로 아래에 `**한국어** · [简体中文](README.md) · …` 형태로 두고, 모든 언어가 서로를 상대 경로로 링크해야 합니다.
3. **`LICENSE`는 예외**: MIT 원문은 영어판만 유효하며 `LICENSE.zh-CN.md` / `LICENSE.ja.md`를 참고 번역으로 둡니다. 파일 첫머리에 "비공식 번역, 영어 원문이 우선"임을 명시해야 합니다.

제출 전에 로컬에서 `bash tools/check-docs.sh`를 실행하세요(다섯 벌의 구비, 전환 줄 상호 링크, 일본어판에 간체 용어 잔존 여부, 그리고 다섯 언어의 버전 배지·`versionCode`·테스트 건수가 `app/build.gradle.kts`와 실측값에 맞는지를 검사합니다).
새 문서를 추가하면 `tools/check-docs.sh`의 `DOC_BASES` 배열에 파일 이름을 넣어야 검사가 적용됩니다.

## 코드 규칙

- Activity 하나에 일 하나: 대화, 설정, 음성 엔진, 노래는 각각 독립이며 공유 로직은 `VoicevoxEngine` / `SongRenderer`에 둡니다.
- **모든 엔진 호출은 직렬**이어야 합니다. `VoicevoxEngine`의 메서드는 모두 `@Synchronized`이며 새 메서드도 그렇게 하세요. 하위 `Synthesizer`는 스레드 세이프하지 않습니다.
- 긴 작업은 `worker`(단일 스레드 Executor)에서만 돌리고 UI는 `ui.post`를 씁니다. `renderToken` 증가로 취소합니다.
- 사용자에게 보이는 모든 문자열은 `strings.xml`에 넣고 **5개 언어를 동기화**합니다(`values/` 영어, `values-zh-rCN/` 간체, `values-zh-rTW/` 번체, `values-ja/` 일본어, `values-ko/` 한국어). 하드코딩은 금지하며, 빠진 항목은 조용히 영어로 폴백합니다.
- 색과 간격은 테마 속성(`?attr/colorSurface`, `?attr/colorPrimary`)을 거쳐 지정하고 색 값을 직접 쓰지 않습니다.
- 주석은 "무엇을 했는지"를 되풀이하지 말고 "왜"를 씁니다. 오디오 타임라인에 닿는 곳은 단위(tick / 프레임 / 샘플)를 명확히 적습니다.
- 순수 로직(구간 분할, 가져오기·내보내기, 캐시 키)은 단위 테스트 가능한 클래스에 두고 `app/src/test`에 사례를 추가합니다.

## 오디오 타임라인의 세 가지 철칙

아래 세 제약은 실제로 발생했던 결함에서 나왔으며 새 코드는 반드시 지켜야 합니다.

1. **tick이 유일한 시간 기준**입니다(1박 = `tpq` tick). 초를 중간 값으로 쓰지 마세요.
2. `SongScore.chunks()`의 0번 구간은 tick 0에서, 이후 구간은 이전 구간 끝에서 시작합니다. 그렇지 않으면 전주와 구간 사이 빈 박이 사라집니다(0.18.1에서 수정).
3. 엔진은 악보 앞뒤가 모두 쉼이어야 하며 `toEngineScore()`가 이를 채웁니다. 그것을 우회해 `Score`를 직접 만들지 마세요.

## 커밋 메시지

Conventional Commits를 쓰고 본문에 동기와 검증 방법을 적습니다.

```
feat(api): /sing_frame_f0 및 /sing_frame_volume 추가
fix(export): 내보낼 때 전주 공백 유지
docs: LICENSE-SCOPE 및 licenses/ 보강
```

한 커밋은 한 가지 일만 합니다. 포맷팅이나 재정렬을 기능 커밋에 섞지 마세요.

## Pull Request

함께 적어 주세요.

1. **동기**: 어떤 문제를 풀며 왜 이 방식인지
2. **영향 범위**: 캐시 키, 악보 구조, API 프로토콜을 건드리는지(이미 설치한 사용자에게 영향)
3. **검증**: 실행한 명령과 통과한 단위 테스트. 실기 검증이 없으면 "미검증"이라고 분명히 적기
4. **5개 언어 확인**: 새 문구가 en / zh-rCN / zh-rTW / ja / ko에 모두 있는지
5. **라이선스**: 서드파티 코드·모델·글꼴을 추가하면 `THIRD-PARTY-NOTICES`와 `licenses/`에 약관도 함께 보강

## AI 생성 코드에 대해

이 프로젝트는 AI 지원을 많이 쓰며, 금지하지 않지만 **고지와 책임**을 요구합니다.

- PR 설명에 어느 부분이 AI 생성이고 어디까지 한 줄씩 검토했는지 적습니다.
- AI가 만든 코드도 `:app:testDebugUnitTest`와 `:app:assembleDebug`를 통과해야 합니다.
- "돌아갈 것처럼 보이지만" 검증하지 않은 JNI·동시성·오디오 타임라인 코드를 제출하지 마세요.
- [AI 개발 규범](https://github.com/styisme/ai-development-guidelines)을 따릅니다.

## 문제 보고

이슈에는 기기 모델 / Android 버전 / ABI, APK 버전("정보" 화면에서 확인 가능), 재현 절차, 그리고 `adb logcat`에서
`voicevox`, `SongRenderer`, `AndroidRuntime` 관련 부분(있다면)을 적어 주세요. 합성 문제라면 어느 `.vvm`, 어느 styleId,
멀티트랙 여부, WAV 내보내기 여부를 함께 적어 주세요.
