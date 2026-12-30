package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
            CustomerFilterDropdownRow(
                availableCustomers = availableCustomers,
                hasEmptyCustomer = hasEmptyCustomer,
                selectedCustomer = selectedCustomer,
                tagPrefix = tagPrefix,
                onSelectCustomer = onSelectCustomer
            )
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

@Composable
private fun CustomerFilterDropdownRow(
    availableCustomers: List<String>,
    hasEmptyCustomer: Boolean,
    selectedCustomer: String?,
    tagPrefix: String,
    onSelectCustomer: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var anchorWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    val isFiltered = selectedCustomer != null
    val displayLabel = when (selectedCustomer) {
        null -> "Semua Customer"
        EMPTY_CUSTOMER_FILTER -> "(Kosong)"
        else -> selectedCustomer
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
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

        Box(
            modifier = Modifier
                .weight(1f)
                .onSizeChanged { anchorWidthPx = it.width }
        ) {
            Surface(
                onClick = { expanded = true },
                shape = RoundedCornerShape(10.dp),
                color = if (isFiltered) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isFiltered || expanded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("${tagPrefix}_filter_customer_dropdown")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isFiltered) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isFiltered) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isFiltered) {
                        IconButton(
                            onClick = { onSelectCustomer(null) },
                            modifier = Modifier.testTag("${tagPrefix}_filter_customer_clear")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Hapus filter customer",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (expanded) {
                                Icons.Rounded.KeyboardArrowUp
                            } else {
                                Icons.Rounded.KeyboardArrowDown
                            },
                            contentDescription = "Pilih filter customer",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
            }

            val menuWidthMod = if (anchorWidthPx > 0) {
                Modifier.width(with(density) { anchorWidthPx.toDp() })
            } else {
                Modifier
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = menuWidthMod.heightIn(max = 320.dp)
            ) {
                CustomerDropdownOption(
                    label = "Semua Customer",
                    selected = selectedCustomer == null,
                    tag = "${tagPrefix}_filter_customer_all",
                    onClick = {
                        onSelectCustomer(null)
                        expanded = false
                    }
                )
                if (hasEmptyCustomer) {
                    CustomerDropdownOption(
                        label = "(Kosong)",
                        selected = selectedCustomer == EMPTY_CUSTOMER_FILTER,
                        tag = "${tagPrefix}_filter_customer_empty",
                        onClick = {
                            onSelectCustomer(EMPTY_CUSTOMER_FILTER)
                            expanded = false
                        }
                    )
                }
                availableCustomers.forEach { customer ->
                    val isSelected = selectedCustomer?.equals(customer, ignoreCase = true) == true
                    CustomerDropdownOption(
                        label = customer,
                        selected = isSelected,
                        tag = "${tagPrefix}_filter_customer_$customer",
                        onClick = {
                            onSelectCustomer(customer)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomerDropdownOption(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Terpilih",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Spacer(modifier = Modifier.size(18.dp))
            }
        },
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    )
}
