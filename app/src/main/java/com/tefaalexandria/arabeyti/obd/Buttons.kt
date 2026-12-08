package com.tefaalexandria.arabeyti.obd

enum class Act {
    CONNECT, DISCONNECT, CONN_LOG, DEVICE_INFO, PROTOCOL, VOLTAGE, RESET_DONGLE, QUICK_CHECK,
    DTC_ALL, DTC_STORED, DTC_PENDING, DTC_PERMANENT, DTC_CLEAR, MIL, READINESS, DTC_SEARCH, DTC_HISTORY,
    LIVE, RPM, SPEED, COOLANT, IAT, LOAD, THROTTLE, MAP, MAF, TIMING, TRIM, O2, FUEL, OILTEMP,
    CHART, GAUGES, CHANNELS, CHART_EXPORT,
    FF_READ, FF_CODE, FF_COMPARE,
    VIN, CALID, CVN, ECUNAME, OBDSTD, PIDMASKS,
    MODE05, MODE06, MODE08, ACTUATOR, MONITOR_ALL, CAN_STATUS,
    ODO, TRANSMISSION, LOG_START, LOG_STOP, TRIPS, EXPORT_CSV, REPORT,
    HELP_CODE, HELP_CONNECT
}

data class Btn(val act: Act, val label: String, val group: String)

val DASHBOARD: List<Btn> = listOf(
    Btn(Act.GAUGES, "قاييس لايف", "العدادات"),

    Btn(Act.PROTOCOL, "البروتوكول", "الاتصال"),
    Btn(Act.DEVICE_INFO, "بيانات الدنقل", "الاتصال"),
    Btn(Act.VOLTAGE, "فولت البطارية", "الاتصال"),
    Btn(Act.QUICK_CHECK, "فحص سريع", "الاتصال"),
    Btn(Act.RESET_DONGLE, "إعادة تشغيل الدنقل", "الاتصال"),
    Btn(Act.DISCONNECT, "قطع الاتصال", "الاتصال"),
    Btn(Act.CONN_LOG, "سجل الاتصال", "الاتصال"),

    Btn(Act.DTC_ALL, "اقرأ كل الأعطال", "الأعطال"),
    Btn(Act.DTC_STORED, "أعطال مخزنة", "الأعطال"),
    Btn(Act.DTC_PENDING, "أعطال معلقة", "الأعطال"),
    Btn(Act.DTC_PERMANENT, "أعطال دائمة", "الأعطال"),
    Btn(Act.DTC_CLEAR, "امسح الأعطال", "الأعطال"),
    Btn(Act.MIL, "لمبة الموتور", "الأعطال"),
    Btn(Act.READINESS, "جاهزية الفحص", "الأعطال"),
    Btn(Act.DTC_SEARCH, "معنى كود", "الأعطال"),
    Btn(Act.DTC_HISTORY, "سجل الأعطال", "الأعطال"),

    Btn(Act.LIVE, "بيانات حية", "بيانات حية"),
    Btn(Act.RPM, "لفات الموتور", "بيانات حية"),
    Btn(Act.SPEED, "السرعة", "بيانات حية"),
    Btn(Act.COOLANT, "حرارة المية", "بيانات حية"),
    Btn(Act.IAT, "حرارة هوا السحب", "بيانات حية"),
    Btn(Act.LOAD, "حمل الموتور", "بيانات حية"),
    Btn(Act.THROTTLE, "موضع الخنق", "بيانات حية"),
    Btn(Act.MAP, "ضغط المنفولد", "بيانات حية"),
    Btn(Act.MAF, "تدفق الهوا", "بيانات حية"),
    Btn(Act.TIMING, "توقيت الشرارة", "بيانات حية"),
    Btn(Act.TRIM, "تصحيح الوقود", "بيانات حية"),
    Btn(Act.O2, "حساسات الأكسجين", "بيانات حية"),
    Btn(Act.FUEL, "مستوى البنزين", "بيانات حية"),
    Btn(Act.OILTEMP, "حرارة الزيت", "بيانات حية"),


    Btn(Act.FF_READ, "Freeze frame", "لحظة العطل"),
    Btn(Act.FF_CODE, "كود العطل المسجّل", "لحظة العطل"),
    Btn(Act.FF_COMPARE, "قارن بالقراءة الحالية", "لحظة العطل"),

    Btn(Act.VIN, "رقم الشاسيه VIN", "معلومات العربية"),
    Btn(Act.CALID, "كود المعايرة", "معلومات العربية"),
    Btn(Act.CVN, "بصمة الكنترول", "معلومات العربية"),
    Btn(Act.ECUNAME, "اسم الكنترول", "معلومات العربية"),
    Btn(Act.OBDSTD, "معيار OBD", "معلومات العربية"),
    Btn(Act.PIDMASKS, "القراءات المدعومة", "معلومات العربية"),
    Btn(Act.ODO, "العداد الكلي", "معلومات العربية"),
    Btn(Act.TRANSMISSION, "بيانات الفتيس", "معلومات العربية"),

    Btn(Act.MODE05, "اختبار حساسات O2", "اختبارات"),
    Btn(Act.MODE06, "اختبارات المكونات", "اختبارات"),
    Btn(Act.MODE08, "اختبار تسريب البنزين", "اختبارات"),
    Btn(Act.ACTUATOR, "تشغيل مكوّن", "اختبارات"),
    Btn(Act.MONITOR_ALL, "مراقبة الباص", "اختبارات"),
    Btn(Act.CAN_STATUS, "حالة شبكة CAN", "اختبارات"),


    Btn(Act.HELP_CODE, "إيه معنى الكود؟", "مساعدة"),
    Btn(Act.HELP_CONNECT, "الدنقل مش شغال؟", "مساعدة")
)
