package io.github.ravindren_sm.openstream.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PosterLoaderMemoryTest {

    @Test fun `PosterLoader trimMemory and clearCache succeed cleanly`() {
        PosterLoader.trimMemory(0)
        PosterLoader.trimMemory(-100)
        PosterLoader.clearCache()
        assertEquals(0, PosterLoader.cacheBytes())
    }
}
