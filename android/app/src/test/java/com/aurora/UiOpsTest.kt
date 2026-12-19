package com.aurora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UiOpsTest {
    @Test fun readsOnlyClosedValues() {
        val reply = JSONObject("""{"reply":"Listo","show":"reminders","ui":{
            "view":{"calendar":"week","date":"2026-12-22","tasks":"kanban","filter":"today"},
            "ops":[{"op":"added","kind":"reminder","id":41},{"op":"moved","kind":"task","id":19,"to":"doing"},
                   {"op":"explode","kind":"task","id":1},{"op":"added","kind":"evento","id":2},{"op":"done","kind":"task"},
                   {"op":"changed","kind":"reminder","id":7,"day":"mañana"}]}}""")
        val ui = UiCommand.parse(reply)!!
        assertEquals(UiView("week", "2026-12-22", null, "today"), ui.view)
        assertEquals(listOf(UiOp("added", "reminder", 41), UiOp("moved", "task", 19, "doing"), UiOp("changed", "reminder", 7)), ui.ops)
        assertEquals("t19", ui.ops[1].key)
    }

    @Test fun oldHubHasNoUi() {
        assertNull(UiCommand.parse(JSONObject("""{"reply":"hola","show":"tasks"}""")))
        assertNull(UiCommand.parse(JSONObject("""{"ui":{"view":{"calendar":"año"}}}""")))
        assertNull(UiCommand.parse(null))
    }
}
