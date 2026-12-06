package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.ArchitectureInsight
import com.example.model.InsightCategory
import com.example.model.QuantaniumKnowledgeBase
import com.example.ui.theme.QuantaniumTheme

enum class QuantaniumSection {
  ARCHITECTURE,
  BUILD_INFO,
}

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      QuantaniumTheme {
        QuantaniumApp()
      }
    }
  }
}

@Composable
fun QuantaniumApp() {
  var currentSection by rememberSaveable { mutableStateOf(QuantaniumSection.ARCHITECTURE) }

  BackHandler(enabled = currentSection != QuantaniumSection.ARCHITECTURE) {
    currentSection = QuantaniumSection.ARCHITECTURE
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
  ) {
    val useRail = maxWidth >= 680.dp

    if (useRail) {
      Row(modifier = Modifier.fillMaxSize()) {
        NavigationRail(
          containerColor = MaterialTheme.colorScheme.surface,
        ) {
          Spacer(modifier = Modifier.height(24.dp))
          NavigationRailItem(
            selected = currentSection == QuantaniumSection.ARCHITECTURE,
            onClick = { currentSection = QuantaniumSection.ARCHITECTURE },
            icon = {
              Icon(
                imageVector = if (currentSection == QuantaniumSection.ARCHITECTURE) Icons.Filled.Shield else Icons.Outlined.Shield,
                contentDescription = stringResource(R.string.nav_architecture),
              )
            },
            label = { Text(stringResource(R.string.nav_architecture)) },
            modifier = Modifier.testTag("nav_architecture_rail"),
          )
          NavigationRailItem(
            selected = currentSection == QuantaniumSection.BUILD_INFO,
            onClick = { currentSection = QuantaniumSection.BUILD_INFO },
            icon = {
              Icon(
                imageVector = if (currentSection == QuantaniumSection.BUILD_INFO) Icons.Filled.Build else Icons.Outlined.Build,
                contentDescription = stringResource(R.string.nav_build_info),
              )
            },
            label = { Text(stringResource(R.string.nav_build_info)) },
            modifier = Modifier.testTag("nav_build_info_rail"),
          )
        }
        Scaffold(
          contentWindowInsets = WindowInsets(0, 0, 0, 0),
          containerColor = MaterialTheme.colorScheme.background,
        ) { innerPadding ->
          QuantaniumContentHost(
            section = currentSection,
            modifier = Modifier
              .fillMaxSize()
              .padding(innerPadding),
          )
        }
      }
    } else {
      Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
          NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
          ) {
            NavigationBarItem(
              selected = currentSection == QuantaniumSection.ARCHITECTURE,
              onClick = { currentSection = QuantaniumSection.ARCHITECTURE },
              icon = {
                Icon(
                  imageVector = if (currentSection == QuantaniumSection.ARCHITECTURE) Icons.Filled.Shield else Icons.Outlined.Shield,
                  contentDescription = stringResource(R.string.nav_architecture),
                )
              },
              label = { Text(stringResource(R.string.nav_architecture)) },
              modifier = Modifier.testTag("nav_architecture_tab"),
            )
            NavigationBarItem(
              selected = currentSection == QuantaniumSection.BUILD_INFO,
              onClick = { currentSection = QuantaniumSection.BUILD_INFO },
              icon = {
                Icon(
                  imageVector = if (currentSection == QuantaniumSection.BUILD_INFO) Icons.Filled.Build else Icons.Outlined.Build,
                  contentDescription = stringResource(R.string.nav_build_info),
                )
              },
              label = { Text(stringResource(R.string.nav_build_info)) },
              modifier = Modifier.testTag("nav_build_info_tab"),
            )
          }
        },
      ) { innerPadding ->
        QuantaniumContentHost(
          section = currentSection,
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        )
      }
    }
  }
}

@Composable
private fun QuantaniumContentHost(
  section: QuantaniumSection,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier,
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 720.dp),
    ) {
      when (section) {
        QuantaniumSection.ARCHITECTURE -> ArchitectureOverviewScreen()
        QuantaniumSection.BUILD_INFO -> BuildAndSigningScreen()
      }
    }
  }
}

@Composable
private fun ArchitectureOverviewScreen() {
  var selectedCategory by rememberSaveable { mutableStateOf(InsightCategory.ALL) }
  var expandedInsightId by rememberSaveable { mutableStateOf<String?>("siso_checkpoint") }

  val filteredInsights = if (selectedCategory == InsightCategory.ALL) {
    QuantaniumKnowledgeBase.insights
  } else {
    QuantaniumKnowledgeBase.insights.filter { it.category == selectedCategory }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("architecture_list"),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      QuantaniumHeroHeader()
    }

    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = stringResource(R.string.section_aerium_tricks),
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = stringResource(R.string.section_aerium_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          InsightCategory.entries.forEach { category ->
            FilterChip(
              selected = selectedCategory == category,
              onClick = { selectedCategory = category },
              label = { Text(category.label) },
              colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.primary,
              ),
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("filter_chip_${category.name.lowercase()}"),
            )
          }
        }
      }
    }

    items(filteredInsights, key = { it.id }) { insight ->
      InsightCard(
        insight = insight,
        expanded = expandedInsightId == insight.id,
        onToggle = {
          expandedInsightId = if (expandedInsightId == insight.id) null else insight.id
        },
      )
    }
  }
}

@Composable
private fun QuantaniumHeroHeader() {
  Surface(
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Box(
      modifier = Modifier
        .background(
          Brush.linearGradient(
            colors = listOf(
              MaterialTheme.colorScheme.surface,
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            ),
          ),
        )
        .padding(20.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Image(
          painter = painterResource(id = R.drawable.ic_quantanium_mark_1796564823391),
          contentDescription = stringResource(R.string.cd_app_logo),
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(16.dp)),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.app_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
          ) {
            Text(
              text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun InsightCard(
  insight: ArchitectureInsight,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  Card(
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      width = 1.dp,
      color = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline,
    ),
    modifier = Modifier
      .fillMaxWidth()
      .animateContentSize(animationSpec = spring())
      .testTag("insight_card_${insight.id}")
      .clickable(onClick = onToggle),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = insight.category.label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
          Text(
            text = insight.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Icon(
          imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
          contentDescription = stringResource(
            if (expanded) R.string.action_collapse else R.string.action_expand,
          ),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.minimumInteractiveComponentSize(),
        )
      }

      Text(
        text = insight.summary,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outline)
          insight.technicalDetails.forEach { bullet ->
            Row(
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.Top,
            ) {
              Box(
                modifier = Modifier
                  .padding(top = 7.dp)
                  .size(6.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primary),
              )
              Text(
                text = bullet,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BuildAndSigningScreen() {
  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("build_info_list"),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      Text(
        text = stringResource(R.string.section_workspace_status),
        style = MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
    }

    item {
      Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          BuildMetadataRow(
            label = stringResource(R.string.label_version),
            value = "${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outline)
          BuildMetadataRow(
            label = stringResource(R.string.label_application_id),
            value = BuildConfig.APPLICATION_ID,
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outline)
          BuildMetadataRow(
            label = stringResource(R.string.label_build_type),
            value = BuildConfig.BUILD_TYPE,
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outline)
          BuildMetadataRow(
            label = stringResource(R.string.label_maintainer),
            value = stringResource(R.string.author_credit),
          )
          HorizontalDivider(color = MaterialTheme.colorScheme.outline)
          BuildMetadataRow(
            label = stringResource(R.string.label_license),
            value = stringResource(R.string.value_license),
          )
        }
      }
    }

    item {
      InfoNoticeCard(
        icon = Icons.Outlined.Key,
        title = stringResource(R.string.keystore_notice_title),
        body = stringResource(R.string.keystore_notice_body),
      )
    }

    item {
      InfoNoticeCard(
        icon = Icons.Outlined.Memory,
        title = stringResource(R.string.memory_notice_title),
        body = stringResource(R.string.memory_notice_body),
      )
    }
  }
}

@Composable
private fun BuildMetadataRow(label: String, value: String) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .semantics(mergeDescendants = true) {},
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.width(12.dp))
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun InfoNoticeCard(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  body: String,
) {
  Card(
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(18.dp),
      horizontalArrangement = Arrangement.spacedBy(14.dp),
      verticalAlignment = Alignment.Top,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = stringResource(R.string.cd_status_icon),
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(24.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = body,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
