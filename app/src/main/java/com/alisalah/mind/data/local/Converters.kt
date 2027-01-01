package com.alisalah.mind.data.local

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromSourceType(value: SourceType): String = value.name

    @TypeConverter
    fun toSourceType(value: String): SourceType =
        SourceType.entries.firstOrNull { it.name == value } ?: SourceType.NOTE

    @TypeConverter
    fun fromItemStatus(value: ItemStatus): String = value.name

    @TypeConverter
    fun toItemStatus(value: String): ItemStatus =
        ItemStatus.entries.firstOrNull { it.name == value } ?: ItemStatus.READY

    @TypeConverter
    fun fromMessageRole(value: MessageRole): String = value.name

    @TypeConverter
    fun toMessageRole(value: String): MessageRole =
        MessageRole.entries.firstOrNull { it.name == value } ?: MessageRole.USER
}
