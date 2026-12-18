package app.recalliq.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.ui.theme.Ok

/** "Works offline · 0 B sent" pill shown on the Ask screen. */
@Composable
fun PrivacyBadge(bytesSent: Long, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(8.dp).background(Ok, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(
            "Works offline · ${formatBytes(bytesSent)} sent",
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes / (1024 * 1024)} MB"
}

fun ItemKind.label(): String = when (this) {
    ItemKind.TRAVEL -> "Travel"
    ItemKind.WIFI -> "Wi-Fi"
    ItemKind.RECEIPT -> "Receipt"
    ItemKind.BILL -> "Bill"
    ItemKind.CONTACT -> "Contact"
    ItemKind.ID -> "ID card"
    ItemKind.NOTE -> "Note"
    ItemKind.OFFER -> "Offer"
}

/** The one fact that best sums up an item, for list rows. */
fun MemoryItem.headline(): String? = when (kind) {
    ItemKind.TRAVEL -> fact("pnr")?.let { "PNR $it" }
    ItemKind.WIFI -> fact("network")
    ItemKind.RECEIPT, ItemKind.BILL -> fact("amount")
    ItemKind.CONTACT -> fact("phone") ?: fact("email")
    ItemKind.ID -> fact("person")
    ItemKind.NOTE -> null
    ItemKind.OFFER -> fact("offerCode") ?: fact("offerBenefit")
}
