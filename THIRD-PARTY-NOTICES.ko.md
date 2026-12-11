# 서드파티 구성 요소와 라이선스

**한국어** · [简体中文](THIRD-PARTY-NOTICES.md) · [繁體中文](THIRD-PARTY-NOTICES.zh-TW.md) · [English](THIRD-PARTY-NOTICES.en.md) · [日本語](THIRD-PARTY-NOTICES.ja.md)

이 저장소에는 **소스와 Gradle/AAR 의존성**만 들어 있습니다. 실행에 필요한 큰 바이너리 자산(음성 모델, 사전)은
`tools/fetch-assets.sh`가 상류 공식 릴리스에서 받아오며 git에 넣지 않습니다. 파일 하나가 GitHub 100 MB 한도를
넘기도 하고, 상류 버전을 따라가기에도 이 편이 낫습니다.

라이선스 경계(어디까지 MIT이고 어디부터 아닌지)는 [LICENSE-SCOPE.ko.md](./LICENSE-SCOPE.ko.md)에, 약관 원문은
[`licenses/`](./licenses/)에 있습니다. 각 원문에는 중국어·영어 참고 번역이 붙어 있고 [licenses/README.md](./licenses/README.md)에서
들어갈 수 있습니다. 번역은 이해를 돕기 위한 것이며 효력은 원문을 따릅니다.

## APK에 함께 배포되는 구성 요소

| 구성 요소 | 버전 | 라이선스 | 출처 |
| --- | --- | --- | --- |
| VOICEVOX CORE(`voicevoxcore-android`) | 0.17.1 | MIT(© 2021 Hiroshiba Kazuyuki) | `app/libs/voicevoxcore-android-0.17.1.aar`, [VOICEVOX/voicevox_core](https://github.com/VOICEVOX/voicevox_core) |
| voicevox_onnxruntime | 1.17.3 | **VOICEVOX ONNX Runtime 이용약관**(MIT ONNX Runtime 기반이지만 배포판에 별도 약관) | `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so`, [VOICEVOX/onnxruntime-builder](https://github.com/VOICEVOX/onnxruntime-builder) |
| Open JTalk 사전 | 1.11.1 | 수정 BSD 3조항(© 2009 나라첨단과학기술대학원대학) | `app/src/main/assets/dict/`, 패키지에 `COPYING` 동봉 |
| VOICEVOX 음성 모델(`0.vvm` / `s0.vvm`) | 0.17.1 | VOICEVOX 음성 모델 이용약관 + 캐릭터별 약관 | [VOICEVOX/voicevox_vvm](https://github.com/VOICEVOX/voicevox_vvm) releases, 전문은 `app/src/main/assets/licenses/voicevox_vvm_TERMS.txt` |
| 즌코 계열 음성 모델 이용약관 | 2026-12-06 취득 | 즌다몬 등 9개 캐릭터의 본체 약관(SSS / 즌코 기획, 일본법) | <https://zunko.jp/con_ongen_kiyaku.html>, 전문은 `app/src/main/assets/licenses/ZUNKO-VOICE-TERMS.txt` |
| Gson | 2.10.1 | Apache-2.0 | Maven Central |
| AndroidX / Material Components | core-ktx 1.13.1 / appcompat 1.7.0 / material 1.12.0 / constraintlayout 2.1.4 | Apache-2.0 | Google Maven |
| Kotlin 표준 라이브러리 / kotlinx-coroutines | 1.9.24 / 1.8.1 | Apache-2.0 | Maven Central |
| jump3r(MP3 인코더) | 1.0.5 | **LGPL-2.1**(LAME 3.98.4의 순수 Java 포팅) | `app/libs/jump3r-1.0.5.jar`, [Sciss/jump3r](https://github.com/Sciss/jump3r) / [Maven Central](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/jump3r-1.0.5.jar), 약관 원문 `licenses/JUMP3R-LGPL-2.1.txt`(패키지의 `assets/legal/licenses/`) |

> `jump3r`는 **유일한 LGPL 구성 요소**입니다. 사용 방식은 공식 jar를 그대로 `app/libs/`에 넣어 APK로 컴파일하는 것이며
> **바이트코드를 한 줄도 고치지 않았습니다**. jar와 소스 모두 위 두 주소에서 그대로 받을 수 있어 누구나 같은 버전의 jar로
> 다시 빌드하고 교체해 재패키징할 수 있습니다. 앱의 "라이선스 및 크레딧" 화면에 LGPL-2.1 전문이 있습니다.
> 이 구성 요소는 "노래 → MP3 내보내기" 경로에만 등장하며 WAV 내보내기는 거치지 않습니다.

> `0.vvm` / `s0.vvm`은 **음성 모델**입니다. VOICEVOX 음성 모델 이용약관은 "組み込んで再配布"를 허용하므로
> 음성 모델을 APK에 넣어 배포하는 것은 허가되지만, 약관 원문을 유지하고 오디오를 공개할 때 `VOICEVOX:캐릭터명`을
> 표기해야 합니다. 캐릭터별 추가 제한(정치, 종교, 비방 등)은 약관 원문에 있으며 이 프로젝트 코드의 MIT와 무관합니다.
> `voicevox_vvm_TERMS.txt`의 캐릭터별 절은 "자세한 내용은 zunko.jp 참고"와 링크만 두고 있으므로, 이 저장소는 그 페이지 본문
> (`ZUNKO-VOICE-TERMS.txt`)도 함께 넣어 오프라인에서도 실제 조건을 읽을 수 있게 했습니다. 그러지 않으면 목차만 주고
> 조문을 주지 않는 셈이 됩니다.

## 개발·빌드에만 쓰는 구성 요소

| 구성 요소 | 라이선스 | 용도 |
| --- | --- | --- |
| Gradle / AGP / Kotlin 컴파일러 | Apache-2.0 | 빌드 |
| JUnit 4 | EPL-1.0 | `app/src/test` 단위 테스트 |
| `tools/ust2ustx.py`가 쓰는 Python 표준 라이브러리 | PSF-2.0 | UST→USTX 변환 |

## 샘플

`samples/ustx/`의 `.ustx`는 `tools/make-test-fixtures.py`가 생성한 것으로 음표 위치, 음높이, 가나 가사만 담고
오디오는 없습니다. 음계, 화음, 멀티트랙, 조율 지점 각 한 벌이며 타인 작품의 멜로디나 가사를 포함하지 않으므로
코드와 같이 MIT로 배포합니다. 실제 곡을 변환한 프로젝트는 저장소에 넣지 않으며 로컬 `.samples-private/`에 둡니다.

## 이 프로젝트의 라이선스

코드는 **MIT**이며 [LICENSE](./LICENSE)를 따릅니다. 배포 시 다음을 유지하세요.

- `LICENSE`, `LICENSE-SCOPE.ko.md`, `THIRD-PARTY-NOTICES.ko.md`
- `licenses/` 아래 약관 원문 네 벌
- APK 내 `assets/licenses/`와 `assets/dict/COPYING`

상류가 이슈나 PR로 기여한 코드는 기본적으로 MIT로 병합합니다. 동의하지 않는다면 PR에서 미리 밝혀 주세요.
</content>
