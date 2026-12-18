package com.github.gbandszxc.yuuka.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.github.gbandszxc.yuuka.R

@Composable
fun YuukaLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.yuuka_logo),
        contentDescription = null,
        modifier = modifier,
    )
}
