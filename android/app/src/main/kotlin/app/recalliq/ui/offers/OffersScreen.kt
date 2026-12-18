package app.recalliq.ui.offers

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.recalliq.domain.answer.OfferTracker
import app.recalliq.domain.answer.BillTracker
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.offers.OfferStore
import app.recalliq.ui.theme.Teal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class OffersViewModel @Inject constructor(repository: MemoryRepository, private val store: OfferStore) : ViewModel() {
    val bills: StateFlow<List<BillTracker.Bill>> = repository.observeCount()
        .map { BillTracker.all(repository.ofKind(ItemKind.BILL, 2000) + repository.ofKind(ItemKind.RECEIPT, 2000), LocalDate.now()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val offers: StateFlow<List<OfferTracker.Offer>> = combine(
        repository.observeCount().map { repository.ofKind(ItemKind.OFFER, 2000) },
        store.dismissed,
    ) { items, dismissed -> OfferTracker.all(items, LocalDate.now(), dismissed) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun dismiss(offer: OfferTracker.Offer) = store.dismiss(offer.key)
}

/** Active offers by soonest expiry, and expired ones, from SMS, chats, screenshots and PDFs on this phone. */
@Composable
fun OffersScreen(onOpenItem: (String) -> Unit, vm: OffersViewModel = hiltViewModel()) {
    val offers by vm.offers.collectAsStateWithLifecycle()
    val bills by vm.bills.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current
    // Reminders a day before an offer ends need this on Android 13+.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = offers.filter { category == null || it.category == category }
    val active = shown.filter { it.active }
    val expired = shown.filter { !it.active }
    Column(Modifier.fillMaxSize()) {
        Text(if (section == 0) "Offers & coupons" else "Bills & dues", Modifier.padding(20.dp, 20.dp, 20.dp, 8.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = section == 0, onClick = { section = 0 }, label = { Text("Offers") })
            FilterChip(selected = section == 1, onClick = { section = 1 }, label = { Text("Bills") })
        }
        if (section == 1) { BillsList(bills, onOpenItem); return@Column }
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Active (${active.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Expired (${expired.size})") })
        }
        // Only categories that have offers, most offers first.
        val categories = offers.groupingBy { it.category }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        if (categories.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = category == null, onClick = { category = null }, label = { Text("All") })
            categories.forEach { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c) }) }
        }
        val list = if (tab == 0) active else expired
        if (list.isEmpty()) {
            Text(
                if (tab == 0) "No active offers yet. Offers are found in SMS, chat messages, screenshots and PDFs: switch on SMS and Chat messages in Privacy → Sources." else "No expired offers.",
                Modifier.padding(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.key }) { o ->
                Card(Modifier.fillMaxWidth().clickable { onOpenItem(o.item.id) }) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(o.category, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(o.title, style = MaterialTheme.typography.titleMedium)
                        o.deal.ifBlank { null }?.let { Text(it) }
                        Text(o.when_, color = if (o.active && (o.daysLeft ?: 9) <= 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            o.code?.let { code ->
                                Text(code, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Teal)
                                TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) { Text("Copy") }
                            } ?: Text("", Modifier.weight(1f))
                            TextButton(onClick = { vm.dismiss(o) }) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
    }
}

/** Upcoming (soonest due first), overdue and paid bills. */
@Composable
private fun BillsList(bills: List<BillTracker.Bill>, onOpenItem: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val groups = listOf(
        "Upcoming" to bills.filter { it.status == BillTracker.Status.UPCOMING || it.status == BillTracker.Status.NO_DATE },
        "Overdue" to bills.filter { it.status == BillTracker.Status.OVERDUE },
        "Paid & past" to bills.filter { it.status == BillTracker.Status.PAID || it.status == BillTracker.Status.PAST },
    )
    TabRow(selectedTabIndex = tab) {
        groups.forEachIndexed { n, (name, list) -> Tab(selected = tab == n, onClick = { tab = n }, text = { Text("$name (${list.size})") }) }
    }
    val list = groups[tab].second
    if (list.isEmpty()) Text(
        "No bills here. Bills are read from SMS, email and chat notifications, screenshots and PDFs: switch on SMS and Messages & email in Privacy → Sources.",
        Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list, key = { it.key }) { b ->
            Card(Modifier.fillMaxWidth().clickable { onOpenItem(b.item.id) }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.category?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                    Text(b.title, style = MaterialTheme.typography.titleMedium)
                    b.amount?.let { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Teal) }
                    Text(b.when_, color = if (b.status == BillTracker.Status.OVERDUE || (b.daysLeft ?: 9) <= 1 && b.status == BillTracker.Status.UPCOMING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
