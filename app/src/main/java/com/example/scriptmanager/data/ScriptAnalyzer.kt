package com.example.scriptmanager.data

import com.example.scriptmanager.data.model.RiskFinding
import com.example.scriptmanager.data.model.RiskLevel
import com.example.scriptmanager.data.model.RiskReport

object ScriptAnalyzer {

    private data class Rule(
        val level: RiskLevel,
        val title: String,
        val regex: Regex
    )

    private val rules = listOf(
        // HIGH severity
        Rule(
            level = RiskLevel.HIGH,
            title = "Destructive recursive delete (rm -rf)",
            regex = Regex("""\brm\s+(-[a-zA-Z]*[rR][a-zA-Z]*\s+-[a-zA-Z]*[fF][a-zA-Z]*|-[a-zA-Z]*[fF][a-zA-Z]*\s+-[a-zA-Z]*[rR][a-zA-Z]*|-[a-zA-Z]*([rR][a-zA-Z]*[fF]|[fF][a-zA-Z]*[rR])[a-zA-Z]*)\s+(/(\s|$)|/\*|/data(\s|$|/\*)|/system|/vendor|/sdcard(\s|$|/\*))""")
        ),
        Rule(
            level = RiskLevel.HIGH,
            title = "Raw block device write (dd of=/dev/…)",
            regex = Regex("""\bdd\b.*\bof=/dev/""")
        ),
        Rule(
            level = RiskLevel.HIGH,
            title = "Filesystem format command (mkfs)",
            regex = Regex("""\bmkfs(\.\w+)?\b""")
        ),
        Rule(
            level = RiskLevel.HIGH,
            title = "Direct partition / bootloader flash",
            regex = Regex("""\b(fastboot|flash_image|mke2fs|format_volume)\b|/dev/block/by-name/""")
        ),
        Rule(
            level = RiskLevel.HIGH,
            title = "Remote script execution (curl/wget piped to shell)",
            regex = Regex("""\b(curl|wget)\b.*\|\s*(sh|bash|ash|su)\b""")
        ),
        Rule(
            level = RiskLevel.HIGH,
            title = "Fork bomb pattern detected",
            regex = Regex(""":\(\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:""")
        ),
        // MEDIUM severity
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Device reboot or shutdown command",
            regex = Regex("""\b(reboot|poweroff|svc\s+power\s+(reboot|shutdown))\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Disables SELinux enforcement",
            regex = Regex("""\bsetenforce\s+(0|permissive)\b""", RegexOption.IGNORE_CASE)
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Overly permissive chmod 777",
            regex = Regex("""\bchmod\s+(-[a-zA-Z]+\s+)?0?777\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Remounts partition read-write",
            regex = Regex("""\bmount\b.*\bremount\b.*\brw\b|\bmount\b.*\brw\b.*\bremount\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Modifies package state (pm uninstall/disable)",
            regex = Regex("""\bpm\s+(uninstall|disable|disable-user|clear)\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Modifies Android system settings",
            regex = Regex("""\bsettings\s+(put|delete)\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Modifies firewall / iptables rules",
            regex = Regex("""\b(iptables|ip6tables|nft)\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Modifies system properties (resetprop / setprop)",
            regex = Regex("""\b(resetprop|setprop)\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Invokes recursive delete (rm -rf)",
            regex = Regex("""\brm\s+-[a-zA-Z]*([rR][a-zA-Z]*[fF]|[fF][a-zA-Z]*[rR])[a-zA-Z]*\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Changes file ownership (chown)",
            regex = Regex("""\bchown\b""")
        ),
        Rule(
            level = RiskLevel.MEDIUM,
            title = "Interacts with Magisk / root daemon",
            regex = Regex("""\b(magiskpolicy|supolicy|ksud|apd)\b""")
        )
    )

    fun analyze(content: String): RiskReport {
        if (content.isBlank()) return RiskReport()

        val findings = mutableListOf<RiskFinding>()
        val seenKeys = HashSet<String>()
        var highestLevel = RiskLevel.LOW

        val lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        lines.forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed

            // Strip inline comments conservatively (outside of common URLs like ://)
            val codeLine = stripInlineComment(trimmed)

            var matchedHighOnLine = false
            for (rule in rules) {
                // Avoid flagging generic rm -rf as MEDIUM on a line already flagged as HIGH rm -rf
                if (matchedHighOnLine && rule.level == RiskLevel.MEDIUM && rule.title.contains("rm -rf")) {
                    continue
                }
                if (rule.regex.containsMatchIn(codeLine)) {
                    val key = "${index + 1}:${rule.title}"
                    if (seenKeys.add(key)) {
                        findings.add(
                            RiskFinding(
                                lineNumber = index + 1,
                                level = rule.level,
                                title = rule.title,
                                snippet = trimmed.take(120)
                            )
                        )
                        if (rule.level == RiskLevel.HIGH) {
                            matchedHighOnLine = true
                        }
                        if (rule.level.ordinal > highestLevel.ordinal) {
                            highestLevel = rule.level
                        }
                    }
                }
            }
        }

        val sorted = findings.sortedWith(
            compareByDescending<RiskFinding> { it.level.ordinal }
                .thenBy { it.lineNumber }
        )
        return RiskReport(level = highestLevel, findings = sorted)
    }

    private fun stripInlineComment(line: String): String {
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && !inSingle) {
                escaped = true
                continue
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble
            } else if (c == '#' && !inSingle && !inDouble && (i == 0 || line[i - 1].isWhitespace())) {
                return line.substring(0, i)
            }
        }
        return line
    }
}
