package com.example.scriptmanager.data.model

data class ScriptTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val fileName: String,
    val category: String,
    val useRoot: Boolean,
    val content: String
) {
    companion object {
        val ALL = listOf(
            ScriptTemplate(
                id = "basic",
                title = "Basic Shell",
                subtitle = "Clean starter template with safe flags",
                fileName = "new_script.sh",
                category = "General",
                useRoot = false,
                content = """
                    #!/system/bin/sh
                    set -eu

                    echo "Script started at $(date)"
                    echo "Running as: $(id)"
                    echo "Arguments: $*"
                """.trimIndent() + "\n"
            ),
            ScriptTemplate(
                id = "device_info",
                title = "Device Info",
                subtitle = "Print Android, kernel, memory & SELinux info",
                fileName = "device_info.sh",
                category = "System",
                useRoot = false,
                content = """
                    #!/system/bin/sh

                    echo "=== Device Information ==="
                    echo "Model:   $(getprop ro.product.model)"
                    echo "Android: $(getprop ro.build.version.release) (SDK $(getprop ro.build.version.sdk))"
                    echo "Patch:   $(getprop ro.build.version.security_patch)"
                    echo "Kernel:  $(uname -r)"
                    echo "Arch:    $(uname -m)"
                    echo "SELinux: $(getenforce 2>/dev/null || echo 'Unknown')"
                    echo ""
                    echo "=== Memory ==="
                    head -n 3 /proc/meminfo
                """.trimIndent() + "\n"
            ),
            ScriptTemplate(
                id = "magisk_check",
                title = "Root / Module Status",
                subtitle = "Inspect Magisk, KernelSU, APatch & BusyBox",
                fileName = "root_status.sh",
                category = "Magisk",
                useRoot = true,
                content = """
                    #!/system/bin/sh

                    echo "=== Root Environment ==="
                    id
                    if command -v magisk >/dev/null 2>&1; then
                      echo "Magisk: $(magisk -V 2>/dev/null)"
                    fi
                    if [ -d /data/adb/modules ]; then
                      echo ""
                      echo "=== Installed Modules ==="
                      for mod in /data/adb/modules/*; do
                        [ -d "${'$'}mod" ] || continue
                        name=$(basename "${'$'}mod")
                        if [ -f "${'$'}mod/disable" ]; then
                          echo "[DISABLED] ${'$'}name"
                        else
                          echo "[ACTIVE]   ${'$'}name"
                        fi
                      done
                    fi
                """.trimIndent() + "\n"
            ),
            ScriptTemplate(
                id = "sysctl_tweak",
                title = "Sysctl / VM Check",
                subtitle = "Inspect kernel VM & network parameters",
                fileName = "vm_check.sh",
                category = "Performance",
                useRoot = true,
                content = """
                    #!/system/bin/sh

                    echo "=== Current VM Settings ==="
                    for key in swappiness dirty_ratio dirty_background_ratio vfs_cache_pressure; do
                      path="/proc/sys/vm/${'$'}key"
                      if [ -r "${'$'}path" ]; then
                        echo "${'$'}key = $(cat "${'$'}path")"
                      fi
                    done
                """.trimIndent() + "\n"
            ),
            ScriptTemplate(
                id = "cache_trim",
                title = "Trim App Caches",
                subtitle = "Run pm trim-caches safely with root",
                fileName = "trim_caches.sh",
                category = "Cleanup",
                useRoot = true,
                content = """
                    #!/system/bin/sh
                    set -e

                    echo "Free space before:"
                    df -h /data
                    echo ""
                    echo "Trimming app caches…"
                    pm trim-caches 999G
                    echo ""
                    echo "Free space after:"
                    df -h /data
                """.trimIndent() + "\n"
            ),
            ScriptTemplate(
                id = "interactive",
                title = "Interactive Prompt",
                subtitle = "Example script reading live stdin input",
                fileName = "interactive.sh",
                category = "General",
                useRoot = false,
                content = """
                    #!/system/bin/sh

                    echo "Enter your name:"
                    read -r NAME
                    echo "Hello, ${'$'}{NAME:-stranger}!"
                    echo "Continue? (y/n)"
                    read -r ANS
                    echo "You answered: ${'$'}ANS"
                """.trimIndent() + "\n"
            )
        )
    }
}
