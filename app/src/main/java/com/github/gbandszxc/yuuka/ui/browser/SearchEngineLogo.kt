package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.repository.SearchEngine
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons

@Composable
internal fun SearchEngineLogo(engine: SearchEngine) {
    val badge = Modifier.size(28.dp).background(Color.White, CircleShape)
    val drawable = when (engine) {
        SearchEngine.Bing -> R.drawable.engine_bing
        SearchEngine.Google -> R.drawable.engine_google
        SearchEngine.DuckDuckGo -> R.drawable.engine_duckduckgo
        SearchEngine.Baidu -> R.drawable.engine_baidu
        SearchEngine.Custom -> {
            Icon(
                imageVector = YuukaIcons.Sliders,
                contentDescription = stringResource(R.string.search_engine_custom_desc),
                tint = LocalYuukaColors.current.accent,
                modifier = badge.padding(5.dp),
            )
            return
        }
    }
    Image(
        painter = painterResource(drawable),
        contentDescription = engine.displayName,
        modifier = if (engine == SearchEngine.Baidu) badge else badge.padding(3.dp),
    )
}
