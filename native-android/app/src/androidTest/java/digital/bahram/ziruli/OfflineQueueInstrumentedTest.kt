package digital.bahram.ziruli

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OfflineQueueInstrumentedTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun textQueuePersistsEncryptedAndSupportsExplicitRemoval() {
        val userId = UUID.randomUUID().toString()
        val queue = OfflineMessageQueue(context, userId)
        val message = queue.add("conversation-1", "secret offline text")

        val preferences = context.getSharedPreferences("ziruli_pending_$userId", Context.MODE_PRIVATE)
        val encrypted = preferences.getString("pending_messages_encrypted", null)
        assertNotNull(encrypted)
        assertFalse(encrypted!!.contains("secret offline text"))
        assertEquals(message.id, OfflineMessageQueue(context, userId).load().single().id)

        queue.remove(message.id)
        assertEquals(0, OfflineMessageQueue(context, userId).load().size)
    }

    @Test
    fun textQueueMigrationEncryptsLegacyPlaintext() {
        val userId = UUID.randomUUID().toString()
        val preferences = context.getSharedPreferences("ziruli_pending_$userId", Context.MODE_PRIVATE)
        val legacy = """[{"id":"legacy-1","conversation_id":"conversation-1","body":"old pending text","created_at":1234}]"""
        preferences.edit().putString("pending_messages", legacy).commit()

        val migrated = OfflineMessageQueue(context, userId).load()
        assertEquals("old pending text", migrated.single().body)
        assertNull(preferences.getString("pending_messages", null))
        val encrypted = preferences.getString("pending_messages_encrypted", null)
        assertNotNull(encrypted)
        assertFalse(encrypted!!.contains("old pending text"))
    }

    @Test
    fun corruptedTextQueueFailsClosedInsteadOfSilentlyDroppingMessages() {
        val userId = UUID.randomUUID().toString()
        val queue = OfflineMessageQueue(context, userId)
        queue.add("conversation-1", "keep this message")
        val preferences = context.getSharedPreferences("ziruli_pending_$userId", Context.MODE_PRIVATE)
        val original = Base64.decode(preferences.getString("pending_messages_encrypted", null), Base64.NO_WRAP)
        original[original.lastIndex] = (original.last().toInt() xor 0x01).toByte()
        preferences.edit().putString("pending_messages_encrypted", Base64.encodeToString(original, Base64.NO_WRAP)).commit()

        assertThrows(Exception::class.java) { queue.load() }
    }

    @Test
    fun attachmentQueueEncryptsBytesAndMetadataAndSupportsRetryRead() {
        val userId = UUID.randomUUID().toString()
        val queue = OfflineAttachmentQueue(context, userId)
        val bytes = "offline attachment payload".toByteArray()
        val item = queue.add("conversation-private", "secret-name.txt", "text/plain", "file", bytes)

        val preferences = context.getSharedPreferences("ziruli_pending_attachments_$userId", Context.MODE_PRIVATE)
        val encryptedMetadata = preferences.getString("pending_encrypted", null)
        assertNotNull(encryptedMetadata)
        assertFalse(encryptedMetadata!!.contains("secret-name.txt"))
        assertFalse(encryptedMetadata.contains("conversation-private"))

        val restoredQueue = OfflineAttachmentQueue(context, userId)
        val restoredItem = restoredQueue.load().single()
        assertEquals(item.id, restoredItem.id)
        assertArrayEquals(bytes, restoredQueue.read(restoredItem))

        restoredQueue.remove(item.id)
        assertEquals(0, restoredQueue.load().size)
    }
}
