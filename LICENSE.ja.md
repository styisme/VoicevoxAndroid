# MIT ライセンス（日本語参考訳）

[简体中文](LICENSE.zh-CN.md) · [English (authoritative)](LICENSE) · **日本語**

> ⚠️ 本ファイルは [`LICENSE`](LICENSE) の**非公式な日本語参考訳**です。訳文と英語原文に差異がある場合は、英語原文が
> 優先します。再配布・法務確認・コンプライアンス審査では英語原文を引用してください。

MIT License

Copyright (c) 2026 styisme

本ソフトウェアおよび関連する文書ファイル（以下「本ソフトウェア」）の複製を取得するすべての人に対し、本ソフトウェアを
無制限に扱うことを無償で許諾します。これには、使用、複製、変更、結合、公開、配布、サブライセンス、および/または
本ソフトウェアの複製を販売する権利、ならびに本ソフトウェアを提供された人に同様の行為を許諾する権利が含まれますが、
以下の条件を満たす場合に限ります。

上記の著作権表示および本許諾表示は、本ソフトウェアのすべての複製または重要な部分に含めるものとします。

本ソフトウェアは「現状のまま」提供され、明示的または黙示的を問わず、いかなる保証も伴いません。これには、商品性、
特定目的への適合性、および権利非侵害の保証が含まれますが、これらに限りません。いかなる場合も、著作者または著作権者は、
契約、不法行為その他の事由を問わず、本ソフトウェア、本ソフトウェアの使用、またはその他の取引に起因または関連して
生じた請求、損害、その他の責任について責任を負いません。

---

本 MIT ライセンスは、本リポジトリで**自作したソースコード**（`app/src/main/java/com/styisme/voicevoxport/`、
`app/src/main/res/`、`tools/`、Gradle スクリプトおよびドキュメント）のみを対象とします。

以下は MIT の対象**外**であり、それぞれ原権利者の規約に従います。詳細は [LICENSE-SCOPE.md](LICENSE-SCOPE.md)：

- `app/libs/voicevoxcore-android-0.17.1.aar` —— MIT、© 2021 Hiroshiba Kazuyuki
- `app/src/main/jniLibs/*/libvoicevox_onnxruntime.so` —— VOICEVOX ONNX Runtime 利用規約（MIT ではない）
- `app/src/main/assets/dict/` —— Open JTalk 辞書、修正 BSD、© 2009 奈良先端科学技術大学院大学
- `app/src/main/assets/models/*.vvm` —— VOICEVOX 音声モデル利用規約（アプリ内での再配布は可、クレジット必須）
- `samples/ustx/` —— `tools/make-test-fixtures.py` が生成した音階・和音のサンプルで、MIT の対象（第三者の作品を含まない）
