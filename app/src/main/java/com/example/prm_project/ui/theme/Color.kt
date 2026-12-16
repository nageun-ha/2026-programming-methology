package com.example.prm_project.ui.theme

import androidx.compose.ui.graphics.Color

// 컬러 토큰. 값의 기준은 documents/wireframe.md 4번 표다.

// 라이트
val LightBackground = Color(0xFFF8F9FB)
val LightSurface = Color(0xFFFFFFFF)
val LightBorder = Color(0xFFE5E8EE)
val LightPrimary = Color(0xFFFF453A)
val LightText = Color(0xFF1D1D1F)
val LightRestLane = Color(0xFFECEFF3)
val LightRestText = Color(0xFF48484A)
val LightPerfect = Color(0xFF30D158)
val LightGreat = Color(0xFF0A84FF)

// 다크
val DarkBackground = Color(0xFF000000)
val DarkSurface = Color(0xFF141416)
val DarkBorder = Color(0xFF262629)
val DarkPrimary = Color(0xFFB8FF00)
val DarkText = Color(0xFFFFFFFF)
val DarkRestLane = Color(0xFF1C1C1E)
val DarkRestText = Color(0xFF8E8E93)
val DarkPerfect = Color(0xFFB8FF00)
val DarkGreat = Color(0xFF32D7FF)

// 다크 대비 보정: 누르는 요소의 경계가 배경과 3:1 이상(WCAG 1.4.11)이 되게 시안 다크 값을 밝혔다.
val DarkCard = Color(0xFF2C2C31)
val DarkBar = Color(0xFF1C1C1F)
val DarkOutline = Color(0xFF8A8A93)
val DarkSubText = Color(0xFFB4B4BC)
val DarkSelected = Color(0xFF4A5E00)

// 공통: BAD·MISS 등급과 관절 이탈 비네트
val GradeBad = Color(0xFFFF9F0A)
val WarningRed = Color(0xFFFA2D48)
