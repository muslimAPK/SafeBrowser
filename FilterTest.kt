import com.safebrowser.app.Filter
import org.junit.Assert.*
import org.junit.Test

class FilterTest {
    @Test fun matching() {
        val list = setOf("bad.example")
        assertTrue(Filter.isBlocked("bad.example", list))
        assertTrue(Filter.isBlocked("cdn.BAD.example.", list))
        assertFalse(Filter.isBlocked("notbad.example", list))
    }
}
