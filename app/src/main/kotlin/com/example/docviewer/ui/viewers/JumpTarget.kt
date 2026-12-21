package com.example.docviewer.ui.viewers

data class JumpTarget(
    val primaryIndex: Int,
    val secondaryIndex: Int = 0,
    val seq: Int,
)
