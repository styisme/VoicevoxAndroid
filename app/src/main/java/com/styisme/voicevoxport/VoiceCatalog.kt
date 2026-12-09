package com.styisme.voicevoxport

/**
 * 全部 VOICEVOX 声库目录（voicevox_vvm 0.17.1）。
 *
 * 这份表不是手写的，是从每个 `.vvm` 的 zip 头里把 `metas.json` 直接读出来生成的：
 * 包名、角色、风格名、styleId 全部与官方发布物一一对应，改版本时重新生成即可。
 *
 * 为什么不全打包进 APK：talk 用的 27 个包合计约 **1.65 GB**，
 * 一个 APK 装不下（也没人愿意从 CDN 拖 1.6GB 去装）。所以随包只带 0.vvm，
 * 其余在本应用内的「声库」页按需下载，下载完立刻热加载进正在运行的引擎，不用重启。
 *
 * 歌唱用的 `s0.vvm`（frame_decode/sing，82 风格）不在表里：本移植只做 talk 合成。
 */
object VoiceCatalog {

    /** 官方发布地址；换版本只改这一行 + 重新生成 packs。 */
    const val BASE_URL = "https://github.com/VOICEVOX/voicevox_vvm/releases/download/0.17.1/"

    data class StyleEntry(val name: String, val id: Int)

    data class CharacterEntry(val name: String, val styles: List<StyleEntry>)

    /** 一个 `.vvm` 文件 = 一个下载包，可能含多个角色。 */
    data class Pack(val file: String, val bytes: Long, val characters: List<CharacterEntry>) {
        val styleCount: Int get() = characters.sumOf { it.styles.size }
    }

    val packs: List<Pack> = listOf(
        Pack(
            file = "0.vvm",
            bytes = 59308488L,
            characters = listOf(
                CharacterEntry(
                    name = "四国めたん",
                    styles = listOf(
                        StyleEntry("ノーマル", 2),
                        StyleEntry("あまあま", 0),
                        StyleEntry("ツンツン", 6),
                        StyleEntry("セクシー", 4),
                    ),
                ),
                CharacterEntry(
                    name = "ずんだもん",
                    styles = listOf(
                        StyleEntry("ノーマル", 3),
                        StyleEntry("あまあま", 1),
                        StyleEntry("ツンツン", 7),
                        StyleEntry("セクシー", 5),
                    ),
                ),
                CharacterEntry(
                    name = "春日部つむぎ",
                    styles = listOf(
                        StyleEntry("ノーマル", 8),
                    ),
                ),
                CharacterEntry(
                    name = "雨晴はう",
                    styles = listOf(
                        StyleEntry("ノーマル", 10),
                    ),
                ),
            ),
        ),
        Pack(
            file = "1.vvm",
            bytes = 60571189L,
            characters = listOf(
                CharacterEntry(
                    name = "冥鳴ひまり",
                    styles = listOf(
                        StyleEntry("ノーマル", 14),
                    ),
                ),
            ),
        ),
        Pack(
            file = "2.vvm",
            bytes = 59308683L,
            characters = listOf(
                CharacterEntry(
                    name = "九州そら",
                    styles = listOf(
                        StyleEntry("ノーマル", 16),
                        StyleEntry("あまあま", 15),
                        StyleEntry("ツンツン", 18),
                        StyleEntry("セクシー", 17),
                    ),
                ),
            ),
        ),
        Pack(
            file = "3.vvm",
            bytes = 63346737L,
            characters = listOf(
                CharacterEntry(
                    name = "波音リツ",
                    styles = listOf(
                        StyleEntry("ノーマル", 9),
                        StyleEntry("クイーン", 65),
                    ),
                ),
                CharacterEntry(
                    name = "中国うさぎ",
                    styles = listOf(
                        StyleEntry("ノーマル", 61),
                        StyleEntry("おどろき", 62),
                        StyleEntry("こわがり", 63),
                        StyleEntry("へろへろ", 64),
                    ),
                ),
            ),
        ),
        Pack(
            file = "4.vvm",
            bytes = 59304904L,
            characters = listOf(
                CharacterEntry(
                    name = "玄野武宏",
                    styles = listOf(
                        StyleEntry("ノーマル", 11),
                    ),
                ),
                CharacterEntry(
                    name = "剣崎雌雄",
                    styles = listOf(
                        StyleEntry("ノーマル", 21),
                    ),
                ),
            ),
        ),
        Pack(
            file = "5.vvm",
            bytes = 57611312L,
            characters = listOf(
                CharacterEntry(
                    name = "四国めたん",
                    styles = listOf(
                        StyleEntry("ささやき", 36),
                        StyleEntry("ヒソヒソ", 37),
                    ),
                ),
                CharacterEntry(
                    name = "ずんだもん",
                    styles = listOf(
                        StyleEntry("ささやき", 22),
                        StyleEntry("ヒソヒソ", 38),
                    ),
                ),
                CharacterEntry(
                    name = "九州そら",
                    styles = listOf(
                        StyleEntry("ささやき", 19),
                    ),
                ),
            ),
        ),
        Pack(
            file = "6.vvm",
            bytes = 59304854L,
            characters = listOf(
                CharacterEntry(
                    name = "No.7",
                    styles = listOf(
                        StyleEntry("ノーマル", 29),
                        StyleEntry("アナウンス", 30),
                        StyleEntry("読み聞かせ", 31),
                    ),
                ),
            ),
        ),
        Pack(
            file = "7.vvm",
            bytes = 58326212L,
            characters = listOf(
                CharacterEntry(
                    name = "後鬼",
                    styles = listOf(
                        StyleEntry("人間ver.", 27),
                        StyleEntry("ぬいぐるみver.", 28),
                    ),
                ),
            ),
        ),
        Pack(
            file = "8.vvm",
            bytes = 59304782L,
            characters = listOf(
                CharacterEntry(
                    name = "WhiteCUL",
                    styles = listOf(
                        StyleEntry("ノーマル", 23),
                        StyleEntry("たのしい", 24),
                        StyleEntry("かなしい", 25),
                        StyleEntry("びえーん", 26),
                    ),
                ),
            ),
        ),
        Pack(
            file = "9.vvm",
            bytes = 58328935L,
            characters = listOf(
                CharacterEntry(
                    name = "白上虎太郎",
                    styles = listOf(
                        StyleEntry("ふつう", 12),
                        StyleEntry("わーい", 32),
                        StyleEntry("びくびく", 33),
                        StyleEntry("おこ", 34),
                        StyleEntry("びえーん", 35),
                    ),
                ),
            ),
        ),
        Pack(
            file = "10.vvm",
            bytes = 58327087L,
            characters = listOf(
                CharacterEntry(
                    name = "玄野武宏",
                    styles = listOf(
                        StyleEntry("喜び", 39),
                        StyleEntry("ツンギレ", 40),
                        StyleEntry("悲しみ", 41),
                    ),
                ),
                CharacterEntry(
                    name = "ちび式じい",
                    styles = listOf(
                        StyleEntry("ノーマル", 42),
                    ),
                ),
            ),
        ),
        Pack(
            file = "11.vvm",
            bytes = 61687324L,
            characters = listOf(
                CharacterEntry(
                    name = "櫻歌ミコ",
                    styles = listOf(
                        StyleEntry("ノーマル", 43),
                        StyleEntry("第二形態", 44),
                        StyleEntry("ロリ", 45),
                    ),
                ),
                CharacterEntry(
                    name = "ナースロボ＿タイプＴ",
                    styles = listOf(
                        StyleEntry("ノーマル", 47),
                        StyleEntry("楽々", 48),
                        StyleEntry("恐怖", 49),
                        StyleEntry("内緒話", 50),
                    ),
                ),
            ),
        ),
        Pack(
            file = "12.vvm",
            bytes = 59305189L,
            characters = listOf(
                CharacterEntry(
                    name = "†聖騎士 紅桜†",
                    styles = listOf(
                        StyleEntry("ノーマル", 51),
                    ),
                ),
                CharacterEntry(
                    name = "雀松朱司",
                    styles = listOf(
                        StyleEntry("ノーマル", 52),
                    ),
                ),
                CharacterEntry(
                    name = "麒ヶ島宗麟",
                    styles = listOf(
                        StyleEntry("ノーマル", 53),
                    ),
                ),
            ),
        ),
        Pack(
            file = "13.vvm",
            bytes = 61686018L,
            characters = listOf(
                CharacterEntry(
                    name = "春歌ナナ",
                    styles = listOf(
                        StyleEntry("ノーマル", 54),
                    ),
                ),
                CharacterEntry(
                    name = "猫使アル",
                    styles = listOf(
                        StyleEntry("ノーマル", 55),
                        StyleEntry("おちつき", 56),
                        StyleEntry("うきうき", 57),
                    ),
                ),
                CharacterEntry(
                    name = "猫使ビィ",
                    styles = listOf(
                        StyleEntry("ノーマル", 58),
                        StyleEntry("おちつき", 59),
                        StyleEntry("人見知り", 60),
                    ),
                ),
            ),
        ),
        Pack(
            file = "14.vvm",
            bytes = 66281498L,
            characters = listOf(
                CharacterEntry(
                    name = "栗田まろん",
                    styles = listOf(
                        StyleEntry("ノーマル", 67),
                    ),
                ),
                CharacterEntry(
                    name = "あいえるたん",
                    styles = listOf(
                        StyleEntry("ノーマル", 68),
                    ),
                ),
                CharacterEntry(
                    name = "満別花丸",
                    styles = listOf(
                        StyleEntry("ノーマル", 69),
                        StyleEntry("元気", 70),
                        StyleEntry("ささやき", 71),
                        StyleEntry("ぶりっ子", 72),
                        StyleEntry("ボーイ", 73),
                    ),
                ),
                CharacterEntry(
                    name = "琴詠ニア",
                    styles = listOf(
                        StyleEntry("ノーマル", 74),
                    ),
                ),
            ),
        ),
        Pack(
            file = "15.vvm",
            bytes = 67265793L,
            characters = listOf(
                CharacterEntry(
                    name = "ずんだもん",
                    styles = listOf(
                        StyleEntry("ヘロヘロ", 75),
                        StyleEntry("なみだめ", 76),
                    ),
                ),
                CharacterEntry(
                    name = "青山龍星",
                    styles = listOf(
                        StyleEntry("ノーマル", 13),
                        StyleEntry("熱血", 81),
                        StyleEntry("不機嫌", 82),
                        StyleEntry("喜び", 83),
                        StyleEntry("しっとり", 84),
                        StyleEntry("かなしみ", 85),
                        StyleEntry("囁き", 86),
                    ),
                ),
                CharacterEntry(
                    name = "もち子さん",
                    styles = listOf(
                        StyleEntry("ノーマル", 20),
                        StyleEntry("セクシー／あん子", 66),
                        StyleEntry("泣き", 77),
                        StyleEntry("怒り", 78),
                        StyleEntry("喜び", 79),
                        StyleEntry("のんびり", 80),
                    ),
                ),
                CharacterEntry(
                    name = "小夜/SAYO",
                    styles = listOf(
                        StyleEntry("ノーマル", 46),
                    ),
                ),
            ),
        ),
        Pack(
            file = "16.vvm",
            bytes = 59303880L,
            characters = listOf(
                CharacterEntry(
                    name = "後鬼",
                    styles = listOf(
                        StyleEntry("人間（怒り）ver.", 87),
                        StyleEntry("鬼ver.", 88),
                    ),
                ),
            ),
        ),
        Pack(
            file = "17.vvm",
            bytes = 59304258L,
            characters = listOf(
                CharacterEntry(
                    name = "Voidoll",
                    styles = listOf(
                        StyleEntry("ノーマル", 89),
                    ),
                ),
            ),
        ),
        Pack(
            file = "18.vvm",
            bytes = 62519486L,
            characters = listOf(
                CharacterEntry(
                    name = "ぞん子",
                    styles = listOf(
                        StyleEntry("ノーマル", 90),
                        StyleEntry("低血圧", 91),
                        StyleEntry("覚醒", 92),
                        StyleEntry("実況風", 93),
                    ),
                ),
                CharacterEntry(
                    name = "中部つるぎ",
                    styles = listOf(
                        StyleEntry("ノーマル", 94),
                        StyleEntry("怒り", 95),
                        StyleEntry("ヒソヒソ", 96),
                        StyleEntry("おどおど", 97),
                        StyleEntry("絶望と敗北", 98),
                    ),
                ),
            ),
        ),
        Pack(
            file = "19.vvm",
            bytes = 60021787L,
            characters = listOf(
                CharacterEntry(
                    name = "離途",
                    styles = listOf(
                        StyleEntry("ノーマル", 99),
                        StyleEntry("シリアス", 101),
                    ),
                ),
                CharacterEntry(
                    name = "黒沢冴白",
                    styles = listOf(
                        StyleEntry("ノーマル", 100),
                    ),
                ),
            ),
        ),
        Pack(
            file = "20.vvm",
            bytes = 60535324L,
            characters = listOf(
                CharacterEntry(
                    name = "ユーレイちゃん",
                    styles = listOf(
                        StyleEntry("ノーマル", 102),
                        StyleEntry("甘々", 103),
                        StyleEntry("哀しみ", 104),
                        StyleEntry("ささやき", 105),
                        StyleEntry("ツクモちゃん", 106),
                    ),
                ),
            ),
        ),
        Pack(
            file = "21.vvm",
            bytes = 63195138L,
            characters = listOf(
                CharacterEntry(
                    name = "猫使アル",
                    styles = listOf(
                        StyleEntry("つよつよ", 110),
                        StyleEntry("へろへろ", 111),
                    ),
                ),
                CharacterEntry(
                    name = "猫使ビィ",
                    styles = listOf(
                        StyleEntry("つよつよ", 112),
                    ),
                ),
                CharacterEntry(
                    name = "東北ずん子",
                    styles = listOf(
                        StyleEntry("ノーマル", 107),
                    ),
                ),
                CharacterEntry(
                    name = "東北きりたん",
                    styles = listOf(
                        StyleEntry("ノーマル", 108),
                    ),
                ),
                CharacterEntry(
                    name = "東北イタコ",
                    styles = listOf(
                        StyleEntry("ノーマル", 109),
                    ),
                ),
            ),
        ),
        Pack(
            file = "22.vvm",
            bytes = 63409684L,
            characters = listOf(
                CharacterEntry(
                    name = "あんこもん",
                    styles = listOf(
                        StyleEntry("ノーマル", 113),
                        StyleEntry("つよつよ", 114),
                        StyleEntry("よわよわ", 115),
                        StyleEntry("けだるげ", 116),
                    ),
                ),
            ),
        ),
        Pack(
            file = "23.vvm",
            bytes = 60022581L,
            characters = listOf(
                CharacterEntry(
                    name = "あんこもん",
                    styles = listOf(
                        StyleEntry("ささやき", 117),
                    ),
                ),
            ),
        ),
        Pack(
            file = "24.vvm",
            bytes = 60024319L,
            characters = listOf(
                CharacterEntry(
                    name = "夜語トバリ",
                    styles = listOf(
                        StyleEntry("ノーマル", 118),
                        StyleEntry("明るい", 119),
                        StyleEntry("哀しみ", 120),
                        StyleEntry("呆れ", 121),
                    ),
                ),
                CharacterEntry(
                    name = "暁記ミタマ",
                    styles = listOf(
                        StyleEntry("ノーマル", 122),
                        StyleEntry("怒り", 123),
                        StyleEntry("哀しみ", 124),
                        StyleEntry("ささやき", 125),
                    ),
                ),
                CharacterEntry(
                    name = "里石ユカ",
                    styles = listOf(
                        StyleEntry("つぼみ", 126),
                    ),
                ),
            ),
        ),
        Pack(
            file = "25.vvm",
            bytes = 60022590L,
            characters = listOf(
                CharacterEntry(
                    name = "ブイブイ・コバコ",
                    styles = listOf(
                        StyleEntry("ノーマル", 127),
                    ),
                ),
            ),
        ),
        Pack(
            file = "n0.vvm",
            bytes = 75175864L,
            characters = listOf(
                CharacterEntry(
                    name = "女声1",
                    styles = listOf(
                        StyleEntry("ノーマル", 10005),
                    ),
                ),
                CharacterEntry(
                    name = "女声2",
                    styles = listOf(
                        StyleEntry("ノーマル", 10007),
                    ),
                ),
                CharacterEntry(
                    name = "女声3",
                    styles = listOf(
                        StyleEntry("ノーマル", 10004),
                    ),
                ),
                CharacterEntry(
                    name = "女声4",
                    styles = listOf(
                        StyleEntry("ノーマル", 10003),
                    ),
                ),
                CharacterEntry(
                    name = "女声5",
                    styles = listOf(
                        StyleEntry("ノーマル", 10008),
                    ),
                ),
                CharacterEntry(
                    name = "女声6",
                    styles = listOf(
                        StyleEntry("ノーマル", 10006),
                    ),
                ),
                CharacterEntry(
                    name = "男声1",
                    styles = listOf(
                        StyleEntry("ノーマル", 10001),
                    ),
                ),
                CharacterEntry(
                    name = "男声2",
                    styles = listOf(
                        StyleEntry("ノーマル", 10000),
                    ),
                ),
                CharacterEntry(
                    name = "男声3",
                    styles = listOf(
                        StyleEntry("ノーマル", 10002),
                    ),
                ),
            ),
        ),
    )

    /** styleId -> (角色原名, 风格原名)，用于把引擎返回的 id 翻成可显示的名字。 */
    val byStyleId: Map<Int, Pair<String, String>> = buildMap {
        packs.forEach { pack ->
            pack.characters.forEach { character ->
                character.styles.forEach { put(it.id, character.name to it.name) }
            }
        }
    }

    /** 一个包里出现的角色名（去重后用），给下载列表做副标题。 */
    fun characterNames(pack: Pack): List<String> = pack.characters.map { it.name }

    fun packOf(file: String): Pack? = packs.firstOrNull { it.file == file }

    // ------------------------------------------------------------------
    // 名字的本地化
    // ------------------------------------------------------------------

    private val charEn = mapOf(
        "No.7" to "No.7",
        "Voidoll" to "Voidoll",
        "WhiteCUL" to "WhiteCUL",
        "†聖騎士 紅桜†" to "†Holy Knight Benizakura†",
        "あいえるたん" to "Aieru-tan",
        "あんこもん" to "Ankomon",
        "ずんだもん" to "Zundamon",
        "ぞん子" to "Zonko",
        "ちび式じい" to "Chibi-shiki Jii",
        "もち子さん" to "Mochiko-san",
        "ナースロボ＿タイプＴ" to "Nurse Robo Type T",
        "ブイブイ・コバコ" to "Buibui Kobako",
        "ユーレイちゃん" to "Yurei-chan",
        "中国うさぎ" to "Chugoku Usagi",
        "中部つるぎ" to "Chubu Tsurugi",
        "九州そら" to "Kyushu Sora",
        "冥鳴ひまり" to "Meimei Himari",
        "剣崎雌雄" to "Kenzaki Shiyu",
        "四国めたん" to "Shikoku Metan",
        "夜語トバリ" to "Yogatari Tobari",
        "女声1" to "Female 1",
        "女声2" to "Female 2",
        "女声3" to "Female 3",
        "女声4" to "Female 4",
        "女声5" to "Female 5",
        "女声6" to "Female 6",
        "小夜/SAYO" to "Sayo",
        "後鬼" to "Goki",
        "春日部つむぎ" to "Kasukabe Tsumugi",
        "春歌ナナ" to "Haruka Nana",
        "暁記ミタマ" to "Akaki Mitama",
        "東北きりたん" to "Tohoku Kiritan",
        "東北ずん子" to "Tohoku Zunko",
        "東北イタコ" to "Tohoku Itako",
        "栗田まろん" to "Kurita Maron",
        "櫻歌ミコ" to "Sakuraka Miko",
        "波音リツ" to "Namine Ritsu",
        "満別花丸" to "Mitsubetsu Hanamaru",
        "猫使アル" to "Nekoshi Aru",
        "猫使ビィ" to "Nekoshi Bii",
        "玄野武宏" to "Kurono Takehiro",
        "琴詠ニア" to "Kotouto Nia",
        "男声1" to "Male 1",
        "男声2" to "Male 2",
        "男声3" to "Male 3",
        "白上虎太郎" to "Shirakami Kotaro",
        "里石ユカ" to "Satoishi Yuka",
        "雀松朱司" to "Suzumatsu Akashi",
        "離途" to "Rito",
        "雨晴はう" to "Amehare Hau",
        "青山龍星" to "Aoyama Ryusei",
        "麒ヶ島宗麟" to "Kigashima Sourin",
        "黒沢冴白" to "Kurosawa Sabaku",
    )

    /**
     * 中文名：**以萌娘百科的条目名为准**（Template:VOICEVOX 的角色表逐条对照），
     * 萌娘百科没有独立译名的（如 ちび式じい / ナースロボ＿タイプＴ）按「一眼能懂」的原则自译，
     * 纯拉丁名（No.7 / Voidoll / WhiteCUL）与 †聖騎士 紅桜† 这种自带汉字的保持原样。
     * 单测 `VoiceCatalogNamesTest` 会盯住这张表：所有角色都必须有中文名，日文名不许漏成中文。
     */
    private val charZh = mapOf(
        "No.7" to "No.7",
        "Voidoll" to "Voidoll",
        "WhiteCUL" to "WhiteCUL",
        "†聖騎士 紅桜†" to "†圣骑士 红樱†",
        "あいえるたん" to "IL碳",
        "あんこもん" to "安可萌",
        "ずんだもん" to "俊达萌",
        "ぞん子" to "Zone子",
        "ちび式じい" to "迷你式爷爷",
        "もち子さん" to "模型娘饼子",
        "ナースロボ＿タイプＴ" to "护士机器人T型",
        "ブイブイ・コバコ" to "VV·Cobaco",
        "ユーレイちゃん" to "幽灵酱",
        "中国うさぎ" to "中国兔",
        "中部つるぎ" to "中部剑",
        "九州そら" to "九州宇宙",
        "冥鳴ひまり" to "冥鸣阳葵",
        "剣崎雌雄" to "剑崎雌雄",
        "四国めたん" to "四国玫碳",
        "夜語トバリ" to "夜语帷",
        "女声1" to "女声1",
        "女声2" to "女声2",
        "女声3" to "女声3",
        "女声4" to "女声4",
        "女声5" to "女声5",
        "女声6" to "女声6",
        "小夜/SAYO" to "小夜",
        "後鬼" to "后鬼",
        "春日部つむぎ" to "春日部䌷",
        "春歌ナナ" to "春歌Nana",
        "暁記ミタマ" to "暁記Mitama",
        "東北きりたん" to "东北切蒲英",
        "東北ずん子" to "东北俊子",
        "東北イタコ" to "东北伊达子",
        "栗田まろん" to "栗田栗子",
        "櫻歌ミコ" to "櫻歌Miko",
        "波音リツ" to "波音Ritsu",
        "満別花丸" to "满别花丸",
        "猫使アル" to "猫使R",
        "猫使ビィ" to "猫使B",
        "玄野武宏" to "玄野武宏",
        "琴詠ニア" to "琴咏Nia",
        "男声1" to "男声1",
        "男声2" to "男声2",
        "男声3" to "男声3",
        "白上虎太郎" to "白上虎太郎",
        "里石ユカ" to "里石Yuka",
        "雀松朱司" to "雀松朱司",
        "離途" to "离途",
        "雨晴はう" to "雨晴Hau",
        "青山龍星" to "青山龙星",
        "麒ヶ島宗麟" to "麒ヶ岛宗麟",
        "黒沢冴白" to "黑泽冴白",
    )

    private val styleEn = mapOf(
        "あまあま" to "Sweet",
        "うきうき" to "Cheerful",
        "おこ" to "Angry",
        "おちつき" to "Calm",
        "おどおど" to "Nervous",
        "おどろき" to "Surprised",
        "かなしい" to "Sad",
        "かなしみ" to "Sorrow",
        "けだるげ" to "Listless",
        "こわがり" to "Timid",
        "ささやき" to "Whisper",
        "しっとり" to "Mellow",
        "たのしい" to "Happy",
        "つぼみ" to "Bud",
        "つよつよ" to "Strong",
        "なみだめ" to "Teary",
        "ぬいぐるみver." to "Plushie ver.",
        "のんびり" to "Relaxed",
        "びえーん" to "Wailing",
        "びくびく" to "Jittery",
        "ふつう" to "Normal",
        "ぶりっ子" to "Coy",
        "へろへろ" to "Exhausted",
        "よわよわ" to "Weak",
        "わーい" to "Yay",
        "アナウンス" to "Announce",
        "クイーン" to "Queen",
        "シリアス" to "Serious",
        "セクシー" to "Sexy",
        "セクシー／あん子" to "Sexy / Anko",
        "ツクモちゃん" to "Tsukumo-chan",
        "ツンギレ" to "Tsun-agitated",
        "ツンツン" to "Tsundere",
        "ノーマル" to "Normal",
        "ヒソヒソ" to "Whispering",
        "ヘロヘロ" to "Worn out",
        "ボーイ" to "Boy",
        "ロリ" to "Loli",
        "不機嫌" to "Grumpy",
        "人見知り" to "Shy",
        "人間ver." to "Human ver.",
        "人間（怒り）ver." to "Human (angry) ver.",
        "低血圧" to "Low blood pressure",
        "元気" to "Energetic",
        "内緒話" to "Secret talk",
        "呆れ" to "Dumbfounded",
        "哀しみ" to "Grief",
        "喜び" to "Joy",
        "囁き" to "Whisper",
        "実況風" to "Play-by-play",
        "怒り" to "Angry",
        "恐怖" to "Fear",
        "悲しみ" to "Sadness",
        "明るい" to "Bright",
        "楽々" to "Easygoing",
        "泣き" to "Crying",
        "熱血" to "Hot-blooded",
        "甘々" to "Sweet",
        "第二形態" to "Second form",
        "絶望と敗北" to "Despair and defeat",
        "覚醒" to "Awakened",
        "読み聞かせ" to "Storytelling",
        "鬼ver." to "Oni ver.",
    )

    private val styleZh = mapOf(
        "あまあま" to "甜美",
        "うきうき" to "雀跃",
        "おこ" to "生气",
        "おちつき" to "沉静",
        "おどおど" to "怯生生",
        "おどろき" to "惊讶",
        "かなしい" to "难过",
        "かなしみ" to "哀伤",
        "けだるげ" to "慵懒",
        "こわがり" to "胆小",
        "ささやき" to "耳语",
        "しっとり" to "温润",
        "たのしい" to "愉快",
        "つぼみ" to "花蕾",
        "つよつよ" to "强势",
        "なみだめ" to "含泪",
        "ぬいぐるみver." to "毛绒玩具版",
        "のんびり" to "悠闲",
        "びえーん" to "大哭",
        "びくびく" to "发抖",
        "ふつう" to "普通",
        "ぶりっ子" to "撒娇",
        "へろへろ" to "虚脱",
        "よわよわ" to "弱气",
        "わーい" to "欢呼",
        "アナウンス" to "播报",
        "クイーン" to "女王",
        "シリアス" to "严肃",
        "セクシー" to "性感",
        "セクシー／あん子" to "性感／安子",
        "ツクモちゃん" to "九十九酱",
        "ツンギレ" to "傲娇暴走",
        "ツンツン" to "傲娇",
        "ノーマル" to "普通",
        "ヒソヒソ" to "窃窃私语",
        "ヘロヘロ" to "力竭",
        "ボーイ" to "少年",
        "ロリ" to "萝莉",
        "不機嫌" to "不高兴",
        "人見知り" to "怕生",
        "人間ver." to "人类版",
        "人間（怒り）ver." to "人类（愤怒）版",
        "低血圧" to "低血压",
        "元気" to "元气",
        "内緒話" to "悄悄话",
        "呆れ" to "无语",
        "哀しみ" to "悲哀",
        "喜び" to "喜悦",
        "囁き" to "低语",
        "実況風" to "解说风",
        "怒り" to "愤怒",
        "恐怖" to "恐惧",
        "悲しみ" to "悲伤",
        "明るい" to "明朗",
        "楽々" to "轻松",
        "泣き" to "哭泣",
        "熱血" to "热血",
        "甘々" to "甜腻",
        "第二形態" to "第二形态",
        "絶望と敗北" to "绝望与败北",
        "覚醒" to "觉醒",
        "読み聞かせ" to "朗读绘本",
        "鬼ver." to "鬼版",
    )

    /**
     * 角色名按界面语言显示：日语给原文，其它语言给音译/译名（VOICEVOX 官方没有本地化名，
     * 这里是一套固定音译，缺译时回落到原文，绝不显示空串）。
     *
     * @param lang "ja" / "zh" / "en"
     */
    fun character(nameJa: String, lang: String): String = when (lang) {
        "en" -> charEn[nameJa] ?: nameJa
        "zh" -> charZh[nameJa] ?: nameJa
        else -> nameJa
    }

    fun style(nameJa: String, lang: String): String = when (lang) {
        "en" -> styleEn[nameJa] ?: nameJa
        "zh" -> styleZh[nameJa] ?: nameJa
        else -> nameJa
    }

    /** 下拉框里的一行：「角色 / 风格」，两个部分都按语言本地化。 */
    fun label(characterJa: String, styleJa: String, lang: String): String =
        "${character(characterJa, lang)} / ${style(styleJa, lang)}"

    /** 已知 styleId 的本地化标签；未知 id 返回 null，由调用方回落到引擎自带的名字。 */
    fun labelOfStyleId(styleId: Int, lang: String): String? =
        byStyleId[styleId]?.let { (c, s) -> label(c, s, lang) }
}