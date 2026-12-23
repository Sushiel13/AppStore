# Day Trader Desk

A Windows desktop app around [day-trader-skill](https://github.com/Jakeschincariol/day-trader-skill) (MIT): plan a US-stock
day trade step by step (entry, exit, odds, size and limits, ticket), scan for setups, read news and filings, and get alerts.
It never sends an order; it ends at a ticket you place yourself. Not financial advice.

- `app.py` – the window and the engine. Each button runs one tool from `vendor/` in its own process
- `vendor/` – the original tools, unchanged · `demo/` – their saved sample data · `ui/index.html` – the screen
- The user's files live in `%LOCALAPPDATA%\DayTraderDesk`

Run from source: `pip install pywebview`, then `python app.py`. Test: `python tests/test_ui.py out` (needs Playwright).
`.github/workflows/day-trader-desktop.yml` builds the installer on Windows, installs it, walks the demo in the real window
and pushes the installer, logs and a screenshot to the `ci-day-trader-desktop` branch.
