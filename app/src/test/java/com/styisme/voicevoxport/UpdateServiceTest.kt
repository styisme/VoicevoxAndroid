package com.styisme.voicevoxport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新检查里能离线验的部分：版本比较、atom 解析、说明转纯文本、下载地址拼法。
 *
 * 不测网络与下载：那要真实服务器和文件系统。
 */
class UpdateServiceTest {

    private val feed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom">
          <entry>
            <id>tag:github.com,2008:Repository/1484999415/v0.36.0</id>
            <link rel="alternate" type="text/html" href="https://github.com/styisme/VoicevoxAndroid/releases/tag/v0.36.0"/>
            <title>0.36.0: ZH→JA 音素器</title>
            <content type="html">&lt;p&gt;&lt;strong&gt;中文先转片假名&lt;/strong&gt;&lt;/p&gt;\n&lt;ul&gt;\n&lt;li&gt;418 个音节&lt;/li&gt;\n&lt;li&gt;内置词表&lt;/li&gt;\n&lt;/ul&gt;</content>
          </entry>
          <entry>
            <id>tag:github.com,2008:Repository/1484999415/v0.35.0</id>
            <link rel="alternate" type="text/html" href="https://github.com/styisme/VoicevoxAndroid/releases/tag/v0.35.0"/>
            <title>0.35.0</title>
          </entry>
        </feed>
    """.trimIndent()

    @Test
    fun versionComparisonHandlesPrefixAndMissingParts() {
        assertTrue(UpdateService.compareVersions("0.36.0", "0.35.9") > 0)
        assertTrue(UpdateService.compareVersions("v0.36.0", "0.35.1") > 0)
        assertEquals(0, UpdateService.compareVersions("v0.36.0", "0.36"))
        assertEquals(0, UpdateService.compareVersions("0.36", "0.36.0"))
        assertTrue(UpdateService.compareVersions("0.36", "0.36.1") < 0)
        assertTrue(UpdateService.compareVersions("1.0.0", "0.99.99") > 0)
    }

    @Test
    fun newerMeansStrictlyGreater() {
        assertTrue(UpdateService.isNewer("0.37.0", "0.36.0"))
        assertFalse(UpdateService.isNewer("0.36.0", "0.36.0"))
        assertFalse(UpdateService.isNewer("0.35.0", "0.36.0"))
    }

    @Test
    fun atomFeedGivesLatestTagAndNotes() {
        val release = UpdateService.parseAtom(feed)
        assertEquals("0.36.0", release?.version)
        assertEquals("v0.36.0", release?.githubTag)
        // 说明是 HTML 实体包着的富文本，转纯文本后不该再有标签
        assertTrue(release?.notes?.contains("中文先转片假名") == true)
        assertTrue(release?.notes?.contains("<") == false)
    }

    @Test
    fun malformedFeedIsNull() {
        assertNull(UpdateService.parseAtom("<feed></feed>"))
        assertNull(UpdateService.parseAtom("not xml"))
        // 没有 releases/tag 链接的 entry 不能瞎猜版本
        assertNull(
            UpdateService.parseAtom(
                "<feed><entry><id>tag:github.com,2008:Repository/1/2</id></entry></feed>",
            ),
        )
    }

    @Test
    fun htmlBecomesReadableTextWithBullets() {
        val text = UpdateService.plainText(
            "&lt;p&gt;第一段&lt;/p&gt;&lt;ul&gt;&lt;li&gt;要点&lt;/li&gt;&lt;/ul&gt;",
        )
        assertTrue(text.contains("第一段"))
        assertTrue(text.contains("• 要点"))
    }

    @Test
    fun downloadUrlsFollowReleaseConvention() {
        val release = UpdateService.Release(
            version = "0.36.0",
            notes = "",
            githubTag = "v0.36.0",
            hiwearVersionId = "4075",
        )
        assertEquals(
            "https://github.com/styisme/VoicevoxAndroid/releases/download/v0.36.0/" +
                "VoicevoxAndroid-0.36.0-arm64-v8a-release.apk",
            release.githubApkUrl("arm64-v8a"),
        )
        assertEquals(
            "https://bbs.hiwear.net/resources/3506/version/4075/download",
            release.hiwearApkUrl(),
        )
        // 缺来源时对应地址为空，界面只显示存在的按钮
        assertNull(release.copy(githubTag = null).githubApkUrl("arm64-v8a"))
        assertNull(release.copy(hiwearVersionId = null).hiwearApkUrl())
    }
}
