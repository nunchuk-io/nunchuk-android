package com.nunchuk.android.main.membership.byzantine.addKey

import com.nunchuk.android.core.sheet.SheetOptionType
import com.nunchuk.android.signer.KeyType
import com.nunchuk.android.type.SignerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The key type picked on the assisted key lists must map to one option branch of its own. */
class AssistedSheetOptionTypeTest {

    /** Option types the key-list screens also handle in `onOptionClicked` that are not a key type. */
    private val nonKeyOptionTypes = setOf(
        SheetOptionType.TYPE_DELETE_WALLET,
        SheetOptionType.TYPE_RESTART_WIZARD,
        SheetOptionType.TYPE_EXIT_WIZARD,
        SheetOptionType.TYPE_CANCEL,
        SheetOptionType.TYPE_ONE_OPTION_CONFIRM,
        SheetOptionType.TYPE_FORCE_REFRESH_WALLET,
        // The Coldcard sub-sheet.
        SheetOptionType.TYPE_ADD_COLDCARD_NFC,
        SheetOptionType.TYPE_ADD_COLDCARD_QR,
        SheetOptionType.TYPE_ADD_COLDCARD_FILE,
        SheetOptionType.TYPE_ADD_COLDCARD_USB,
    )

    private val mapped = KeyType.entries.associateWith { it.toAssistedSheetOptionType() }

    @Test
    fun `every key type maps to a distinct option type`() {
        val types = mapped.values.filterNotNull()
        assertEquals(types.size, types.toSet().size)
    }

    @Test
    fun `no key type maps to a non-key option type`() {
        val clashes = mapped.filterValues { it != null && it in nonKeyOptionTypes }
        assertTrue("clashes: $clashes", clashes.isEmpty())
    }

    @Test
    fun `Satochip has its own option type, never the signer ordinal`() {
        assertEquals(SheetOptionType.TYPE_ADD_SATOCHIP, KeyType.SATOCHIP.toAssistedSheetOptionType())
        assertNotEquals(SignerType.SATOCHIP_NFC.ordinal, SheetOptionType.TYPE_ADD_SATOCHIP)
        // The reason: the ordinal is the delete-wallet option.
        assertEquals(SheetOptionType.TYPE_DELETE_WALLET, SignerType.SATOCHIP_NFC.ordinal)
    }

    @Test
    fun `TYPE_ADD_SATOCHIP is unique among the sheet option constants`() {
        val constants = SheetOptionType::class.java.declaredFields
            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == Int::class.javaPrimitiveType }
            .filter { it.name != "TYPE_ADD_SATOCHIP" }
            .map { it.getInt(null) }
        assertTrue(SheetOptionType.TYPE_ADD_SATOCHIP !in constants)
    }

    @Test
    fun `only the Platform key has no assisted option`() {
        assertEquals(listOf(KeyType.PLATFORM_KEY), mapped.filterValues { it == null }.keys.toList())
        assertNull(KeyType.PLATFORM_KEY.toAssistedSheetOptionType())
    }
}
