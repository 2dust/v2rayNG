package com.v2ray.ang.ui.tv.subscription

import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.ui.tv.subscription.SubscriptionControl.Delete
import com.v2ray.ang.ui.tv.subscription.SubscriptionControl.Edit
import com.v2ray.ang.ui.tv.subscription.SubscriptionControl.Enable
import com.v2ray.ang.ui.tv.subscription.SubscriptionControl.Group
import com.v2ray.ang.ui.tv.subscription.SubscriptionControl.Refresh
import com.v2ray.ang.ui.tv.subscription.SubscriptionControl.Share
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TvSubscriptionListTest {

    @Test
    fun `a group with only config links can be updated and paused but has no URL to share`() {
        val link = "https://a.example/1"

        assertEquals(listOf(Group, Refresh, Edit, Delete, Enable), SubscriptionItem(configLinks = link).rowControls())
        assertEquals(listOf(Group, Refresh, Share, Edit, Delete, Enable), SubscriptionItem(url = link).rowControls())
        assertEquals(listOf(Group, Edit, Delete), SubscriptionItem().rowControls())
    }
}
