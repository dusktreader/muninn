package app.muninn.capture

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSyncWorkerTest {
    @Test
    fun computesSha256() {
        val file = File.createTempFile("muninn", ".mp4")
        file.writeText("Muninn")
        try {
            assertEquals("ba4e367d83960c1fcc053fcc233b82004f97e490507a1c7a20b494599fdae11a", sha256(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun classifiesResponses() {
        assertEquals(RequestDisposition.SUCCESS, classifyUploadResponse(201))
        assertEquals(RequestDisposition.PERMANENT_FAILURE, classifyUploadResponse(409))
        assertEquals(RequestDisposition.RETRY, classifyUploadResponse(503))
        assertEquals(RequestDisposition.PERMANENT_FAILURE, classifyUploadResponse(422))
    }
}
