# Day Trader Desk

A Windows desktop app for NSE shares in English, Hindi and Marathi. It runs fixed strategies on every stock, tests them on
that stock's own past, and answers buy signal, wait or do not buy, with reasons, share count, profit and loss after
charges, and alerts. It never places orders. Signals come from rules and are not financial advice.

Version 1 was a window around [day-trader-skill](https://github.com/Jakeschincariol/day-trader-skill) (MIT, Jake Schincariol)
for US stocks; version 2 keeps its idea of a trade checklist with a new engine for India.

- `engine.py` – indicators, strategies, past results, the verdict, charges and position size. No network
- `market.py` – prices and company facts (Yahoo Finance, unofficial), news (Google News, personal non-commercial use only)
- `app.py` – the window, saved trades, stock search · `ui/` – the page and all wording (`lang.js`)
- `data/symbols.json` – NSE equity list and Nifty index members of 23 December 2026
- The user's files live in `%LOCALAPPDATA%\DayTraderDesk`

Run from source: `pip install pywebview`, then `python app.py`. Test: `python tests/test_app.py out` (needs Playwright);
without `out` it tests only the sums. `tests/live.py` tries the real sources. `.github/workflows/day-trader-desktop.yml`
builds the installer on Windows and uses the installed app on live data; results go to `ci-day-trader-desktop`.
