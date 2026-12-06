# Bob Litematics — Плейсхолдеры (PlaceholderAPI)

Поддерживаются оба префикса: **`%bob_...%`** (основной) и **`%mcprojects_...%`** (для обратной совместимости).
Внешний вид всех префиксов настраивается в `config.yml` в секции `placeholders:`.

## Готовые префиксы для чата (FlectonePulse / Chatty / TAB)
Если игрок не состоит в активных проектах, префиксы возвращают **пустую строку `""`** (без лишних скобок и пробелов).

| Плейсхолдер | Описание | Пример вывода |
|---|---|---|
| `%bob_chat_prefix%` | Полный префикс (роль + текущий проект) | `[Гл.Строитель] [Спавн] ` |
| `%bob_chat_prefix_compact%` | Компактный префикс (значок роли + проект) | `★ Спавн ` |
| `%bob_role_prefix%` | Префикс роли в текущем/главном проекте | `[Прораб]` |
| `%bob_role_short%` | Значок роли (`★`, `✦`, `⚒`, `📦`, `⛏`) | `⚒` |
| `%bob_project_prefix%` | Тег текущего проекта | `[Спавн]` |
| `%bob_league_prefix%` | Значок тира сезонной лиги (пусто при 0 очков) | `[Алмаз] ` |

## Роли игрока
| Плейсхолдер | Описание |
|---|---|
| `%bob_role%` / `%bob_role_plain%` | Роль игрока в текущем проекте (с цветом / без цвета) |
| `%bob_role_raw%` | Код роли (`OWNER`, `ASSISTANT`, `FOREMAN`, `SUPPLIER`, `BUILDER`, `NONE`) |
| `%bob_highest_role%` / `%bob_highest_role_prefix%` / `%bob_highest_role_short%` / `%bob_highest_role_raw%` | Наивысшая роль игрока среди всех активных проектов |
| `%bob_is_owner%` / `%bob_is_member%` | `true` или `false` (удобно для условий в TAB / чате) |

## Текущий проект и список проектов игрока
| Плейсхолдер | Описание |
|---|---|
| `%bob_current_project%` | Название текущего проекта (зона, где стоит игрок, иначе его главный проект) |
| `%bob_current_project_id%` | ID текущего проекта |
| `%bob_current_project_percent%` / `%bob_current_project_bar%` | Процент и полоса прогресса текущего проекта |
| `%bob_current_project_role%` / `%bob_current_project_members%` | Роль игрока и число участников текущего проекта |
| `%bob_zone_project%` / `%bob_zone_percent%` | Проект, в зоне которого игрок стоит прямо сейчас (или `""`) |
| `%bob_projects%` | Все активные проекты игрока через запятую |
| `%bob_projects_owned%` | Активные проекты, где игрок Главный строитель |
| `%bob_projects_count%` / `%bob_projects_owned_count%` / `%bob_projects_completed_count%` | Счётчики активных, своих и завершённых проектов |

## Вклад, квесты, призы и лига (для hover-подсказок, TAB и скорборда)
| Плейсхолдер | Описание |
|---|---|
| `%bob_total_blocks%` | Суммарно поставлено блоков (net) по всем проектам |
| `%bob_total_funded%` | Суммарно внесено в фонды проектов |
| `%bob_quest_points%` | Суммарные очки квестов строителей |
| `%bob_pending_prizes%` | Невыданные призы в `/bob claim` |
| `%bob_claimed_materials%` | Количество материалов, которые игрок сейчас добывает |
| `%bob_league_score%` / `%bob_league_tier%` / `%bob_league_tier_plain%` / `%bob_league_rank%` | Личная статистика в Сезонной лиге |
| `%bob_league_top_<1-30>_name\|score\|tier\|tierplain%` | Топ Сезонной лиги |
| `%bob_qtop_<owner>_<1-30>_name\|points\|materials\|progress%` | Топ квестов конкретного Главного строителя |

## Конкретный проект (`project_<id>_...`)
- `%bob_project_<id>_name|state|owner|town|percent|built|bar|containers|reward|members|access%`
- `%bob_project_<id>_player_placed|net|rank|role|role_prefix|role_short|role_raw|is_member%`
- `%bob_project_<id>_top_<1-30>_name|placed|net|share%`
- `%bob_project_<id>_mat_<1-45>_name|storage|placed|required|remaining|percent%`
