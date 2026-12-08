package com.twentygx.tgxcode

import com.twentygx.tgxcode.core.AppJson
import com.twentygx.tgxcode.data.model.CreateProjectResponse
import com.twentygx.tgxcode.data.model.Prefs
import com.twentygx.tgxcode.ui.NewSessionUiState
import com.twentygx.tgxcode.ui.newsession.NewProjectForm
import com.twentygx.tgxcode.ui.newsession.RecentDir
import com.twentygx.tgxcode.ui.newsession.projectNameProblem
import com.twentygx.tgxcode.ui.newsession.projectParents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Start a session › New project: where it may go, what it may be called, and the wire. */
class NewProjectTest {

    private fun dir(path: String) = RecentDir(path, path.substringAfterLast('/'))

    @Test
    fun `the folder holding the most projects leads, and home is always offered last`() {
        val parents = projectParents(
            listOf(
                dir("/home/me/Other/one"),
                dir("/home/me/Projects/a"),
                dir("/home/me/Projects/b"),
                dir("/home/me/Projects/c"),
                dir("/home/me/Other/two"),
            ),
        )
        assertEquals(listOf("/home/me/Projects", "/home/me/Other", "~"), parents)
    }

    @Test
    fun `equal counts keep the newest-first order, and no history still offers home`() {
        assertEquals(listOf("/x", "/y", "~"), projectParents(listOf(dir("/x/a"), dir("/y/b"))))
        assertEquals(listOf("~"), projectParents(emptyList()))
    }

    @Test
    fun `a name is one visible folder`() {
        assertNull(projectNameProblem("tide-clock"))
        assertNull(projectNameProblem("  spaced  "))
        assertNotNull(projectNameProblem(""))
        assertNotNull(projectNameProblem("   "))
        assertNotNull(projectNameProblem("a/b"))
        assertNotNull(projectNameProblem(".."))
        assertNotNull(projectNameProblem(".hidden"))
        assertNotNull(projectNameProblem("x".repeat(256)))
    }

    @Test
    fun `the path joins parent and trimmed name`() {
        assertEquals("~/idea", NewProjectForm(parent = "~", name = " idea ").path)
        assertEquals("/home/me/Projects/idea", NewProjectForm(parent = "/home/me/Projects/", name = "idea").path)
    }

    @Test
    fun `a new project needs a name rather than a picked folder`() {
        val form = NewSessionUiState(cwd = null, prompt = "go", newProject = NewProjectForm(parent = "~"))
        assertNotNull(form.validate())
        assertNull(form.copy(newProject = NewProjectForm(parent = "~", name = "idea")).validate())
    }

    @Test
    fun `the create response decodes, including a git step that failed`() {
        val json = """
            {"ok":false,"path":"/home/me/Projects/idea","repo":null,"sessionId":null,
             "steps":[{"step":"create folder","ok":true,"detail":"/home/me/Projects/idea"},
                      {"step":"git init","ok":false,"detail":"git: not found"}]}
        """.trimIndent()
        val r = AppJson.decodeFromString(CreateProjectResponse.serializer(), json)
        assertEquals("/home/me/Projects/idea", r.path)
        assertEquals("git init", r.steps.first { !it.ok }.step)
    }

    @Test
    fun `fromPhone is read when the bridge sends it, and absent means an older bridge`() {
        val on = AppJson.decodeFromString(Prefs.serializer(), """{"projects":{"colors":{},"fromPhone":true}}""")
        assertEquals(true, on.projects?.fromPhone)
        val old = AppJson.decodeFromString(Prefs.serializer(), """{"projects":{"colors":{}}}""")
        assertFalse(old.projects?.fromPhone == true)
    }
}
