package com.example.scriptmanager.data.model

enum class RiskLevel {
    LOW,
    MEDIUM,
    HIGH
}

data class RiskFinding(
    val lineNumber: Int,
    val level: RiskLevel,
    val title: String,
    val snippet: String
)

data class RiskReport(
    val level: RiskLevel = RiskLevel.LOW,
    val findings: List<RiskFinding> = emptyList()
)
