# Bob Litematics — PlaceholderAPI Placeholders

Both prefixes are supported: **`%bob_...%`** (primary) and **`%mcprojects_...%`** (backward compatibility). All prefix formats are configured in `config.yml` under `placeholders:`.

## Chat Prefixes (FlectonePulse / Chatty / TAB)

If a player is not in an active project, these placeholders return an empty string (`""`).

| Placeholder | Description | Example |
| --- | --- | --- |
| `%bob_chat_prefix%` | Full prefix (role + current project) | `[Owner] [Spawn] ` |
| `%bob_chat_prefix_compact%` | Compact prefix (role icon + project) | `★ Spawn ` |
| `%bob_role_prefix%` | Role prefix in the current or highest project | `[Foreman]` |
| `%bob_role_short%` | Role icon (`★`, `✦`, `⚒`, `📦`, `⛏`) | `⚒` |
| `%bob_project_prefix%` | Current project tag | `[Spawn]` |
| `%bob_league_prefix%` | Seasonal-league tier icon (empty at zero points) | `[Diamond] ` |

## Player Roles

| Placeholder | Description |
| --- | --- |
| `%bob_role%` / `%bob_role_plain%` | Player role in the current project, colored / uncolored |
| `%bob_role_raw%` | Raw role code (`OWNER`, `ASSISTANT`, `FOREMAN`, `SUPPLIER`, `BUILDER`, `NONE`) |
| `%bob_highest_role%` / `%bob_highest_role_prefix%` / `%bob_highest_role_short%` / `%bob_highest_role_raw%` | Highest role across all active projects |
| `%bob_is_owner%` / `%bob_is_member%` | `true` or `false` (useful for TAB/chat conditions) |

## Current Project and Project Lists

| Placeholder | Description |
| --- | --- |
| `%bob_current_project%` | Current project name (the zone the player is in, otherwise their main project) |
| `%bob_current_project_id%` | Current project ID |
| `%bob_current_project_percent%` / `%bob_current_project_bar%` | Current project percentage and progress bar |
| `%bob_current_project_role%` / `%bob_current_project_members%` | Player role and member count in the current project |
| `%bob_zone_project%` / `%bob_zone_percent%` | Project whose zone the player is currently in (or `""`) |
| `%bob_projects%` | All active projects for the player, comma-separated |
| `%bob_projects_owned%` | Active projects where the player is the owner |
| `%bob_projects_count%` / `%bob_projects_owned_count%` / `%bob_projects_completed_count%` | Counts of active, owned, and completed projects |

## Contributions, Quests, Prizes, and League

| Placeholder | Description |
| --- | --- |
| `%bob_total_blocks%` | Total placed blocks (net) across all projects |
| `%bob_total_funded%` | Total amount contributed to project funds |
| `%bob_quest_points%` | Total builder quest points |
| `%bob_pending_prizes%` | Unclaimed prizes available through `/bob claim` |
| `%bob_claimed_materials%` | Number of materials the player is currently gathering |
| `%bob_league_score%` / `%bob_league_tier%` / `%bob_league_tier_plain%` / `%bob_league_rank%` | Personal seasonal-league statistics |
| `%bob_league_top_<1-30>_name\|score\|tier\|tierplain%` | Seasonal-league top list |
| `%bob_qtop_<owner>_<1-30>_name\|points\|materials\|progress%` | Quest leaderboard for a specific project owner |

## Project-Specific Values (`project_<id>_...`)

- `%bob_project_<id>_name|state|owner|town|percent|built|bar|containers|reward|members|access%`
- `%bob_project_<id>_player_placed|net|rank|role|role_prefix|role_short|role_raw|is_member%`
- `%bob_project_<id>_top_<1-30>_name|placed|net|share%`
- `%bob_project_<id>_mat_<1-45>_name|storage|placed|required|remaining|percent%`
