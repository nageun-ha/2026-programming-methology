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

// 다크 표면: 회색 대신 검정에 라임을 섞은 틴트(Material 다크 테마의 강조색 오버레이 방식).
// 누르는 요소의 테두리는 배경과 3:1 이상(WCAG 1.4.11)이 되게 라임 45%를 쓴다.
val DarkCard = Color(0xFF0E1400) // 라임 8%
val DarkTint = Color(0xFF212D00) // 라임 18%: 잔디 빈칸·휴식 레인
val DarkBar = Color(0xFF0E1400) // 하단 탭
val DarkOutline = Color(0xFF527200) // 라임 45%: 카드·버튼 테두리
val DarkSubText = Color(0xFFB4B4BC)
val DarkSelected = Color(0xFF3A5000) // 선택 표시

// 공통: BAD·MISS 등급과 관절 이탈 비네트
val GradeBad = Color(0xFFFF9F0A)
val WarningRed = Color(0xFFFA2D48)
