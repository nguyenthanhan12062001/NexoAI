package com.example

import com.example.validation.ValidationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfficePathAndWorkspaceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `resolveSandboxedPath handles relative and absolute paths securely and blocks escapes`() {
        val workspaceDir = tempFolder.newFolder("workspace_sandbox")

        // 1. Relative path resolution
        val resolvedRel = ValidationEngine.resolveSandboxedPath(workspaceDir, "report.xlsx")
        assertEquals(File(workspaceDir, "report.xlsx").canonicalFile, resolvedRel.canonicalFile)

        // 2. Relative path with ./ prefix
        val resolvedDotRel = ValidationEngine.resolveSandboxedPath(workspaceDir, "./subfolder/data.csv")
        assertEquals(File(workspaceDir, "subfolder/data.csv").canonicalFile, resolvedDotRel.canonicalFile)

        // 3. Absolute path inside workspace sandbox
        val absInside = File(workspaceDir, "nested/doc.pdf").absoluteFile
        val resolvedAbs = ValidationEngine.resolveSandboxedPath(workspaceDir, absInside.absolutePath)
        assertEquals(absInside.canonicalFile, resolvedAbs.canonicalFile)

        // 5. Quoted filename sanitization
        val resolvedQuoted = ValidationEngine.resolveSandboxedPath(workspaceDir, "\"QuanLyKho_TapHoa.xlsx\"")
        assertEquals(File(workspaceDir, "QuanLyKho_TapHoa.xlsx").canonicalFile, resolvedQuoted.canonicalFile)

        // 4. Sandbox escape attempt should throw SecurityException
        assertThrows(SecurityException::class.java) {
            ValidationEngine.resolveSandboxedPath(workspaceDir, "../outside.txt")
        }

        assertThrows(SecurityException::class.java) {
            ValidationEngine.resolveSandboxedPath(workspaceDir, "/etc/passwd")
        }
    }
}
