package ua.smartreminder

/** keys: начала слов на русском, украинском и английском. category: индекс в списке категорий или -1. */
class Tag(val name: String, val color: Long, val category: Int, keys: String) {
  val keys = keys.split(" ")
}

val allTags = listOf(
  Tag("Связь", 0xFF2F6FB0, 0, "позвон звонок набрать написать подзвон дзвінок call phone email"),
  Tag("Покупки", 0xFF2E7D4F, 1, "купи купить магазин продукт заказать придбати замовити buy shop order"),
  Tag("Работа", 0xFF6A4C9C, 2, "встреч совещан отчет отчёт проект клиент презентац зустріч нарад звіт meeting report project client"),
  Tag("Финансы", 0xFF8A6A1F, 3, "оплат заплат счет счёт налог кредит аренд сплат рахунок податок оренд pay bill tax rent"),
  Tag("Дом", 0xFF8D5524, 4, "убра уборк постира полить ремонт мусор прибрати прання сміття clean laundry repair trash"),
  Tag("Здоровье", 0xFFB23A48, -1, "врач лікар аптек таблет лекарств ліки стоматолог анализ аналіз спортзал трениров тренуван doctor pharmacy pill dentist gym"),
  Tag("Семья", 0xFFB0578D, -1, "мам пап дет ребен ребён жен муж бабушк дедушк тато дитин дружин mom dad kid wife husband"),
  Tag("Поездки", 0xFF00838F, -1, "билет поезд самолет самолёт рейс отель вокзал аэропорт квиток потяг літак готель flight train hotel airport"),
  Tag("Учёба", 0xFF455A9C, -1, "урок лекц экзамен курс учеб домашк іспит навчан lesson exam course study"),
)

private val separators = Regex("[^\\p{L}\\p{N}]+")

fun tagsOf(text: String): List<Tag> {
  val words = text.lowercase().split(separators)
  return allTags.filter { tag -> tag.keys.any { key -> words.any { it.startsWith(key) } } }
}

fun autoCategory(title: String): Int? = tagsOf(title).firstOrNull { it.category >= 0 }?.category
