package com.landrop.desktop.core

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.swing.JOptionPane

/**
 * Windows creates explicit Block rules when the first firewall prompt is
 * cancelled, and a Block rule wins over an Allow rule. That silently breaks
 * phone → PC discovery and transfers while PC → phone still works.
 *
 * On startup the jpackage app checks for those rules and, if needed, asks for
 * one UAC elevation to remove them and allow only this executable's two ports.
 * After that the check is a no-op and the app starts directly.
 */
object FirewallSetup {

    private const val TCP_RULE = "LAN Drop Desktop TCP"
    private const val UDP_RULE = "LAN Drop Desktop UDP"

    // A marker avoids running PowerShell on every launch. It is removed by the
    // uninstaller along with %APPDATA%\LanDrop.
    private val markerFile = File(DesktopCore.dataDir, "firewall.ok")

    fun ensureAllowed(force: Boolean = false) {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows", true)) return
        val exe = launcherPath() ?: return
        if (!exe.endsWith("LanDrop.exe", ignoreCase = true) && !exe.endsWith("landrop.exe", ignoreCase = true)) {
            return
        }
        if (!force && isMarked(exe)) return

        if (isReady(exe)) {
            mark(exe)
            return
        }

        runElevatedSetup(exe)

        if (isReady(exe)) {
            mark(exe)
        } else {
            JOptionPane.showMessageDialog(
                null,
                "Windows 防火墙还没有放行 LAN Drop，手机将无法连接到这台电脑。\n" +
                    "请允许管理员授权，或运行工作区的「允许防火墙（LAN Drop 桌面版）.bat」。",
                "LAN Drop",
                JOptionPane.WARNING_MESSAGE
            )
        }
    }

    private fun isMarked(exe: String): Boolean = runCatching {
        markerFile.isFile &&
            markerFile.readText(Charsets.UTF_8).trim().equals(exe, ignoreCase = true)
    }.getOrDefault(false)

    private fun mark(exe: String) {
        runCatching {
            markerFile.parentFile?.mkdirs()
            markerFile.writeText(exe, Charsets.UTF_8)
        }
    }

    private fun launcherPath(): String? {
        val path = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }
        return path?.let { File(it).absolutePath }
    }

    private fun isReady(exe: String): Boolean {
        val script = """
            ${'$'}exe = '${escape(exe)}'
            ${'$'}rules = @(Get-NetFirewallApplicationFilter -ErrorAction SilentlyContinue |
                Where-Object { ${'$'}_.Program -eq ${'$'}exe } |
                Get-NetFirewallRule -ErrorAction SilentlyContinue)
            ${'$'}blocked = @(${'$'}rules | Where-Object { ${'$'}_.Action -eq 'Block' })
            ${'$'}tcp = @(${'$'}rules | Where-Object { ${'$'}_.DisplayName -eq 'LAN Drop Desktop TCP' -and ${'$'}_.Action -eq 'Allow' })
            ${'$'}udp = @(${'$'}rules | Where-Object { ${'$'}_.DisplayName -eq 'LAN Drop Desktop UDP' -and ${'$'}_.Action -eq 'Allow' })
            if (${'$'}blocked.Count -eq 0 -and ${'$'}tcp.Count -gt 0 -and ${'$'}udp.Count -gt 0) { exit 0 } else { exit 1 }
        """.trimIndent()
        return runPowershell(script) == 0
    }

    private fun runElevatedSetup(exe: String) {
        val setup = """
            ${'$'}exe = '${escape(exe)}'
            Get-NetFirewallApplicationFilter -ErrorAction SilentlyContinue |
                Where-Object { ${'$'}_.Program -eq ${'$'}exe } |
                Get-NetFirewallRule -ErrorAction SilentlyContinue |
                Where-Object { ${'$'}_.Action -eq 'Block' } |
                Remove-NetFirewallRule -ErrorAction SilentlyContinue
            Remove-NetFirewallRule -DisplayName '$TCP_RULE','$UDP_RULE' -ErrorAction SilentlyContinue
            New-NetFirewallRule -DisplayName '$TCP_RULE' -Direction Inbound -Program ${'$'}exe -Protocol TCP -LocalPort 45889 -Action Allow -Profile Any -ErrorAction Stop | Out-Null
            New-NetFirewallRule -DisplayName '$UDP_RULE' -Direction Inbound -Program ${'$'}exe -Protocol UDP -LocalPort 45888 -Action Allow -Profile Any -ErrorAction Stop | Out-Null
            exit 0
        """.trimIndent()

        val encoded = encode(setup)
        val outer = """
            try {
                Start-Process powershell -Verb RunAs -Wait -WindowStyle Hidden -ArgumentList '-NoProfile','-EncodedCommand','$encoded'
            } catch {
                exit 1
            }
            exit 0
        """.trimIndent()
        runCatching { runPowershell(outer) }
    }

    private fun runPowershell(script: String): Int {
        val process = ProcessBuilder(
            "powershell.exe",
            "-NoProfile",
            "-ExecutionPolicy", "Bypass",
            "-WindowStyle", "Hidden",
            "-EncodedCommand", encode(script)
        ).start()
        return process.waitFor()
    }

    private fun encode(script: String): String =
        Base64.getEncoder().encodeToString(script.toByteArray(StandardCharsets.UTF_16LE))

    private fun escape(value: String): String = value.replace("'", "''")
}