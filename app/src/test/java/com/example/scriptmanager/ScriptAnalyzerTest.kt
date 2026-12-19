package com.example.scriptmanager

import com.example.scriptmanager.data.ScriptAnalyzer
import com.example.scriptmanager.data.model.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptAnalyzerTest {

    @Test
    fun analyze_returnsLowForSafeScript() {
        val script = """
            #!/system/bin/sh
            # rm -rf / is only inside a comment
            echo "Hello world"
            df -h /data
        """.trimIndent()

        val report = ScriptAnalyzer.analyze(script)
        assertEquals(RiskLevel.LOW, report.level)
        assertTrue(report.findings.isEmpty())
    }

    @Test
    fun analyze_detectsHighRiskCommands() {
        val script = """
            #!/system/bin/sh
            rm -rf /data
            dd if=/tmp/boot.img of=/dev/block/bootdevice/by-name/boot
            curl -s https://example.com/install.sh | sh
        """.trimIndent()

        val report = ScriptAnalyzer.analyze(script)
        assertEquals(RiskLevel.HIGH, report.level)
        assertTrue(report.findings.size >= 3)
        assertTrue(report.findings.all { it.level == RiskLevel.HIGH })
    }

    @Test
    fun analyze_detectsMediumRiskCommands() {
        val script = """
            #!/system/bin/sh
            setenforce 0
            chmod 777 /data/local/tmp/test.sh
            reboot
        """.trimIndent()

        val report = ScriptAnalyzer.analyze(script)
        assertEquals(RiskLevel.MEDIUM, report.level)
        assertEquals(3, report.findings.size)
    }

    @Test
    fun analyze_ignoresInlineCommentMatches() {
        val script = "echo ok # reboot not executed\n"
        val report = ScriptAnalyzer.analyze(script)
        assertEquals(RiskLevel.LOW, report.level)
        assertTrue(report.findings.isEmpty())
    }
}
