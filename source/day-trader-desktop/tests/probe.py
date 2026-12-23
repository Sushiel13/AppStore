"""Which free data sources answer for NSE stocks, and in what shape? Saves samples."""
import http.cookiejar, json, pathlib, sys, urllib.request
out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar())); log = []
def get(name, url, ext="json"):
    try:
        r = op.open(urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*", "Accept-Language": "en-IN,en"}), timeout=25); b = r.read(); (out / f"{name}.{ext}").write_bytes(b); log.append(f"OK {name} {len(b)} {b[:90]!r}"); return b
    except Exception as e: log.append(f"FAIL {name} {e}")
Y = "https://query2.finance.yahoo.com"
get("chart10y", Y + "/v8/finance/chart/RELIANCE.NS?range=10y&interval=1d"); get("chart5m", Y + "/v8/finance/chart/RELIANCE.NS?range=60d&interval=5m"); get("chart1d", Y + "/v8/finance/chart/RELIANCE.NS?range=1d&interval=5m")
get("nifty10y", Y + "/v8/finance/chart/%5ENSEI?range=10y&interval=1d"); get("mm", Y + "/v8/finance/chart/M%26M.NS?range=5d&interval=1d"); get("tcs10y", Y + "/v8/finance/chart/TCS.NS?range=10y&interval=1d"); get("sbin10y", Y + "/v8/finance/chart/SBIN.NS?range=10y&interval=1d")
T = "quarterlyTotalRevenue,quarterlyNetIncome,quarterlyDilutedEPS,annualTotalRevenue,annualNetIncome,annualDilutedEPS,annualStockholdersEquity,annualTotalDebt,annualFreeCashFlow,annualOperatingIncome,annualCashDividendsPaid,trailingMarketCap,trailingPeRatio,trailingPbRatio,trailingForwardPeRatio,trailingPegRatio,trailingDilutedEPS,trailingTotalRevenue,trailingNetIncome".split(",")
get("series", Y + "/ws/fundamentals-timeseries/v1/finance/timeseries/RELIANCE.NS?symbol=RELIANCE.NS&type=" + ",".join(T) + "&period1=1500000000&period2=1800000000")
get("series_bank", Y + "/ws/fundamentals-timeseries/v1/finance/timeseries/SBIN.NS?symbol=SBIN.NS&type=" + ",".join(T) + "&period1=1500000000&period2=1800000000")
get("cookie", "https://fc.yahoo.com", "txt"); c = get("crumb", Y + "/v1/test/getcrumb", "txt")
if c: get("summary", Y + "/v10/finance/quoteSummary/RELIANCE.NS?modules=assetProfile,summaryDetail,defaultKeyStatistics,financialData,calendarEvents,majorHoldersBreakdown&crumb=" + urllib.request.quote(c.decode()))
get("search", Y + "/v1/finance/search?q=tata%20motors&quotesCount=8&newsCount=0"); get("rss", "https://feeds.finance.yahoo.com/rss/2.0/headline?s=RELIANCE.NS&region=IN&lang=en-IN", "xml")
get("gnews", "https://news.google.com/rss/search?q=%22Reliance%20Industries%22%20share%20when:7d&hl=en-IN&gl=IN&ceid=IN:en", "xml"); get("gnews_hi", "https://news.google.com/rss/search?q=Reliance%20Industries%20share%20when:7d&hl=hi&gl=IN&ceid=IN:hi", "xml"); get("gnews_mr", "https://news.google.com/rss/search?q=Reliance%20Industries%20share%20when:7d&hl=mr&gl=IN&ceid=IN:mr", "xml")
get("equity_l", "https://nsearchives.nseindia.com/content/equities/EQUITY_L.csv", "csv")
for n in ("nifty50", "nifty100", "nifty200", "nifty500"):
    get(n, f"https://nsearchives.nseindia.com/content/indices/ind_{n}list.csv", "csv") or get(n + "b", f"https://www.niftyindices.com/IndexConstituent/ind_{n}list.csv", "csv")
(out / "log.txt").write_text("\n".join(log)); print("\n".join(log))
