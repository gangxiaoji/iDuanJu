package app.iduanju.tool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRecipeRuntimeAdapterPlaceholderTest {
    @Test fun placeholderPatternEscapesBothBracesForAndroidIcuRegex() {
        // Android's ICU regex engine rejects an unescaped literal '}' (PatternSyntaxException
        // in ToolRecipeRuntimeAdapter <clinit>, 1.0.77 last_crash.txt). JVM unit tests use the
        // Java regex engine, which tolerates it, so pin the exact ICU-safe pattern text here.
        assertEquals("\\{[A-Za-z0-9_.-]+\\}", ToolRecipeRuntimeAdapter.PLACEHOLDER.pattern)
        assertTrue(ToolRecipeRuntimeAdapter.PLACEHOLDER.matches("{recipe-value_1}"))
    }
}
