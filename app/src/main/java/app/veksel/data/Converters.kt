package app.veksel.data

import androidx.room.TypeConverter

/** 枚举按名字存，改顺序不影响旧数据 */
class Converters {
    @TypeConverter fun kindToString(v: TxKind): String = v.name
    @TypeConverter fun stringToKind(v: String): TxKind = TxKind.valueOf(v)
    @TypeConverter fun originToString(v: TxOrigin): String = v.name
    @TypeConverter fun stringToOrigin(v: String): TxOrigin = TxOrigin.valueOf(v)
    @TypeConverter fun captureToString(v: CaptureStatus): String = v.name
    @TypeConverter fun stringToCapture(v: String): CaptureStatus = CaptureStatus.valueOf(v)
    @TypeConverter fun pendingToString(v: PendingStatus): String = v.name
    @TypeConverter fun stringToPending(v: String): PendingStatus = PendingStatus.valueOf(v)
}
