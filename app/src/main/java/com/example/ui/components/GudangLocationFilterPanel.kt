package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val EMPTY_CUSTOMER_FILTER = "__EMPTY__"

@Composable
fun GudangLocationFilterPanel(
    availableGudang: List<String>,
    availableLocations: List<String>,
    selectedGudang: String?,
    selectedLocation: String?,
    hasActiveFilter: Boolean,
    filteredCount: Int,
    totalCount: Int,
    tagPrefix: String,
    onSelectGudang: (String?) -> Unit,
    onSelectLocation: (String?) -> Unit,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
    unitLabel: String = "item",
    availableCustomers: List<String> = emptyList(),
    hasEmptyCustomer: Boolean = false,
    selectedCustomer: String? = null,
    onSelectCustomer: (String?) -> Unit = {}
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (availableGudang.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(end = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Inventory2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Gudang",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilterChip(
                    selected = selectedGudang == null,
                    onClick = { onSelectGudang(null) },
                    label = { Text("Semua") },
                    modifier = Modifier.testTag("${tagPrefix}_filter_gudang_all")
                )
                availableGudang.forEach { gudang ->
                    val isSelected = selectedGudang?.equals(gudang, ignoreCase = true) == true
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectGudang(if (isSelected) null else gudang) },
                        label = { Text(gudang) },
                        modifier = Modifier.testTag("${tagPrefix}_filter_gudang_$gudang")
                    )
                }
            }
        }

        if (availableLocations.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(end = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Location",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilterChip(
                    selected = selectedLocation == null,
                    onClick = { onSelectLocation(null) },
                    label = { Text("Semua") },
                    modifier = Modifier.testTag("${tagPrefix}_filter_location_all")
                )
                availableLocations.forEach { location ->
                    val isSelected = selectedLocation?.equals(location, ignoreCase = true) == true
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectLocation(if (isSelected) null else location) },
                        label = { Text(location) },
                        modifier = Modifier.testTag("${tagPrefix}_filter_location_$location")
                    )
                }
            }
        }

        if (availableCustomers.isNotEmpty() || hasEmptyCustomer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(end = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Business,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Customer",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilterChip(
                    selected = selectedCustomer == null,
                    onClick = { onSelectCustomer(null) },
                    label = { Text("Semua") },
                    modifier = Modifier.testTag("${tagPrefix}_filter_customer_all")
                )
                if (hasEmptyCustomer) {
                    val isEmptySelected = selectedCustomer == EMPTY_CUSTOMER_FILTER
                    FilterChip(
                        selected = isEmptySelected,
                        onClick = { onSelectCustomer(if (isEmptySelected) null else EMPTY_CUSTOMER_FILTER) },
                        label = { Text("(Kosong)") },
                        modifier = Modifier.testTag("${tagPrefix}_filter_customer_empty")
                    )
                }
                availableCustomers.forEach { customer ->
                    val isSelected = selectedCustomer?.equals(customer, ignoreCase = true) == true
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectCustomer(if (isSelected) null else customer) },
                        label = { Text(customer) },
                        modifier = Modifier.testTag("${tagPrefix}_filter_customer_$customer")
                    )
                }
            }
        }

        if (hasActiveFilter) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Menampilkan $filteredCount dari $totalCount $unitLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onResetFilters,
                    modifier = Modifier.testTag("${tagPrefix}_reset_filter_button")
                ) {
                    Text("Reset Filter")
                }
            }
        }
    }
}
