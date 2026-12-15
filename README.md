# 映間影城｜電影院訂票與訂單管理系統

用 Java 17 和 SQLite 實作的單館影城。觀眾可以選場次、找連座、混搭票種及取消訂單，影城人員則能排片、查單及核對每日營收。網頁版與 Swing 桌面版共用訂票規則和資料庫。

[快速啟動](#快速啟動) · [測試成果](#測試成果) · [書面報告](docs/測試與成果報告.md) · [錄影腳本](docs/錄影腳本.md) · [手機版畫面](docs/screenshots/web-mobile.jpg)

![映間影城網頁版選位畫面，早場全票與學生票合計 520 元](docs/screenshots/web-seats.jpg)

## 快速啟動

先安裝 **JDK 17**、**Maven** 和 Git。用 `mvn -version` 確認 Maven 使用 Java 17。首次建置需要連網下載相依套件，HTTP 整合測試會使用本機臨時連接埠。

```sh
git clone https://github.com/Ayak444/cinema-booking.git
cd cinema-booking
mvn verify
java -jar target/cinema-booking-1.0.0.jar --web
```

在瀏覽器開啟 [http://127.0.0.1:8080](http://127.0.0.1:8080)。伺服器僅監聽本機，按 `Ctrl+C` 結束。JAR 已包含網頁、圖片及 SQLite JDBC，無需另裝資料庫或前端套件。預設資料庫為 `data/cinema.db`，重啟後會保留訂單。

| 使用方式 | 指令 |
|---|---|
| 改用 8081 連接埠 | `java -Dcinema.port=8081 -jar target/cinema-booking-1.0.0.jar --web` |
| 使用獨立展示資料庫 | `java -Dcinema.db=data/demo.db -jar target/cinema-booking-1.0.0.jar --web` |
| 開啟 Swing 桌面版 | `java -jar target/cinema-booking-1.0.0.jar` |

### 試訂一筆早場電影票

1. 在「電影場次」選明天 10:30 的《海岸以北》。若當日沒有該場次，可在「影城管理」新增未來的早場。
2. 選兩個座位或按「推薦連座」，將其中一張改成學生票。早場全票 270 元加學生票 250 元，合計 **NT$520**。
3. 確認訂票並複製編號，前往「查詢訂單」查看明細。距開演至少 30 分鐘時可整筆取消。
4. 取消後確認兩個座位已釋出。收據仍保留成交金額，該放映日的應收金額減少 520 元。

[場次首頁](docs/screenshots/web-home.jpg) · [訂票成功](docs/screenshots/web-receipt.jpg) · [取消後的收據](docs/screenshots/web-cancelled.jpg) · [銷售日報](docs/screenshots/web-sales.jpg)

## 系統功能

| 功能 | 操作與規則 |
|---|---|
| 場次排程 | 以電影長度排定放映時段。同廳時段可相接，重疊會被拒絕。未開演且無訂單紀錄的場次可改期或撤下。 |
| 場次查詢 | 依日期、電影和可訂狀態過濾，並顯示每場的剩餘座位。 |
| 座位選取 | 在座位圖手動選 1–6 席，或取得靠近中央的同排連座。 |
| 票價試算 | 全票 NT$300，學生票 NT$250。12:00 前開演的全票每張折 NT$30。每席可各自選票種。 |
| 確認訂票 | 確認場次、時間與座位後產生訂單編號。遇到場次更改或座位售出時，當筆訂單會整筆拒絕。 |
| 訂單查詢 | 以完整編號查詢，或以放映起迄日與狀態篩選。 |
| 銷售日報 | 依放映日查詢訂單分布、售出席次與應收金額，取消的訂單不計入應收。 |
| 取消訂單 | 距離開演至少 30 分鐘可整筆取消。系統保留成交明細並釋出全部席位。 |

### 2026 年 12 月片單

12 月 15 日至 31 日期間，首次啟動會依臺北時間補入尚未開演且不與原場次衝突的時段。完整排程每天 9 部電影、每部 1 場。既有場次和訂單會保留，重新啟動也不會恢復已撤下的年末場次。檔期外若隔天尚無場次，程式會建立 3 場展示資料。

《海岸以北》10:30、《時間之外》14:00、《夏日回信》19:00 固定放映。另 6 部新片在兩廳輪換 11:00、13:30、16:05、16:35、19:00、21:20 的時段。可用日期列兩側的箭頭切換週次，或直接選日期。

![跨年夜片單，包含霧林深處、雪國慢車、夜雨未央、星光彼岸、第七頁與潮汐之間](docs/screenshots/web-winter.jpg)

## 測試成果

2026 年 12 月 15 日使用 JDK 17 執行 `mvn verify`。JUnit 5 共執行 **138 例**，包含 79 個單元測試、9 個 SQLite 整合測試、31 個 HTTP 整合測試與 19 個 Swing 操作測試。失敗、錯誤與略過均為 0。

| 項目 | 課程要求 | 結果 | 證據 |
|---|---|---|---|
| 有意義的功能 | 超過 5 項 | 8 項 | [功能說明](#系統功能) |
| JUnit 自動化測試 | 採用 JUnit | 138 / 138 通過 | [Surefire 截圖](docs/screenshots/web-junit.jpg) |
| JaCoCo 分支覆蓋率 | 至少 90% | 252 / 272，**92.65%** | [JaCoCo 截圖](docs/screenshots/web-jacoco.jpg) |
| MetricsReloaded WMC | 大於 200 | 46 個類別合計 **265** | [逐類 CSV](docs/metrics-web.csv) · [量測方式](tools/metrics/README.md) |
| 缺陷與修正 | 至少 10 筆 | 11 筆，均有回歸測試 | [重現條件與修正方式](docs/測試與成果報告.md#缺陷與修正) |
| PMD 靜態分析 | 產出報告 | 0 筆違規、0 筆分析錯誤 | [PMD 截圖](docs/screenshots/web-pmd.jpg) |

JaCoCo 的行覆蓋率為 1,065 / 1,119，合計 **95.17%**。覆蓋率範圍為正式 Java 程式碼，瀏覽器 JavaScript 另做操作驗證。Maven 會在全專案分支覆蓋率低於 90% 時讓驗證失敗。

### 測試策略與重現方式

- **邊界值與決策表**　以 0、1、6、7 席檢查訂票限制，交叉比對開演時間與票種，使用固定時鐘測試取消截止前後 1 奈秒。[訂票規則測試](src/test/java/tw/cinema/service/BookingServiceTest.java)
- **並行與交易回滾**　兩個請求同搶 A1，驗證只有一筆成功，再檢查訂單和售位數。另讓第二席寫入失敗，確認第一席也會復原。[HTTP 測試](src/test/java/tw/cinema/web/CinemaWebServerTest.java) · [SQLite 測試](src/test/java/tw/cinema/storage/SqliteCinemaStoreTest.java)
- **年末排程**　固定從 12 月 15 日零時開始，逐日檢查 17 天共 153 場、同廳時段不重疊，並驗證跨年夜截止條件。[排程測試](src/test/java/tw/cinema/service/ShowtimeServiceTest.java)
- **變異測試**　先完成一次 `mvn verify`，再用 Python 3.9 以上執行 `python3 tools/check_mutations.py`。在暫存副本逐一改錯票價、席數及取消期限，三個指定變異都被測試偵測，另計於 11 筆實際缺陷之外。[實驗輸出](docs/mutation-results.txt)

```sh
# 單獨執行訂票規則與搶位案例
mvn "-Dtest=BookingServiceTest" test
mvn "-Dtest=CinemaWebServerTest#parallelBookingRequestsDoNotLeaveSeatsFromTheRejectedOrder" test

# 重新產生完整報告
mvn verify
```

完整報告會在本機建置時產生，GitHub 上可直接查看上表的截圖。若只執行單一測試，請再執行完整驗證以更新報告。

| 報告 | 本機路徑 |
|---|---|
| JUnit / Surefire | `target/surefire-reports/` |
| JaCoCo | `target/site/jacoco/index.html` |
| PMD | `target/reports/pmd.html`、`target/pmd.xml` |

## 專案結構

- [Java 原始碼](src/main/java/tw/cinema) 包含 HTTP 服務、Swing 畫面、領域模型、業務規則與 SQLite 存取。
- [網頁資源](src/main/resources/web) 包含 HTML、CSS、JavaScript 與電影圖片。
- [JUnit 測試碼](src/test/java/tw/cinema) 包含服務、儲存、網頁介面與桌面操作測試。
- [測試工具](tools) 包含變異實驗、MetricsReloaded 量測與打包腳本。

## 期末報告與繳交

[測試與成果報告](docs/測試與成果報告.md) 收錄測試設計、缺陷紀錄及執行畫面。[錄影腳本](docs/錄影腳本.md) 提供 2–3 人的 12 分鐘分鏡。影片須為 5–20 分鐘，每位組員都要露臉，建議搭配子母畫面。將雲端播放連結填入書面報告，ZIP 不含 MP4。

1. 完成 `mvn verify` 後，用 Python 3.9 以上執行 `python3 tools/package_submission.py` 產生草稿。
2. 在書面報告填寫組別、成員、分工比例、個人心得、工具及 AI 使用比例與影片資訊。
3. 執行 `python3 tools/package_submission.py 組別ID`，將最後一個參數換成實際組別代碼，取得 `target/<組別ID>-FPJ.zip`。

壓縮檔包含原始碼、測試碼、可執行 JAR、書面報告、截圖、測試及度量報告和錄影腳本。打包時會移除 JUnit XML 的本機系統屬性，並排除資料庫、影片及舊版簡報。

## 網頁圖片來源

下列照片作為虛構電影的封面示意，皆依 [Unsplash License](https://unsplash.com/license) 使用。

| 使用位置 | 攝影者與原照 |
|---|---|
| 海岸以北 | [Simon 的風雨海岸與燈塔](https://unsplash.com/photos/lighthouse-on-a-rocky-coast-with-stormy-seas-05IGFJVp_yE) |
| 首頁與時間之外 | [Grzegorz Gosieniecki 的捷克布爾諾地下水庫](https://unsplash.com/photos/brick-tunnel-with-arched-pillars-AwcwCWHbIjo) |
| 夏日回信 | [Vincent Yap 的九份山城](https://unsplash.com/photos/hillside-buildings-in-misty-jiufen-qJXZncFt958) |
| 霧林深處 | [Dimitris Iosifidis 的霧林](https://unsplash.com/photos/a-misty-road-through-a-dark-foggy-forest-WLu1PIPJokk) |
| 雪國慢車 | [Gil De Los Santos 的雪地列車](https://unsplash.com/photos/red-train-at-pontresina-station-amow27ri_t4) |
| 夜雨未央 | [Valentin BEAUVAIS 的雨夜街景](https://unsplash.com/photos/a-city-street-at-night-with-neon-lights-vKCQQNX8qs0) |
| 星光彼岸 | [Khaled Ali 的湖畔星空](https://unsplash.com/photos/the-night-sky-is-filled-with-stars-and-the-milky-zUoFphIRgP4) |
| 第七頁 | [Halil Celik 的書架](https://unsplash.com/photos/books-on-shelf-under-warm-light-8CfQ7AlIoGM) |
| 潮汐之間 | [Piotr Musioł 的冰島黑沙灘](https://unsplash.com/photos/a-black-sand-beach-with-cliffs-in-the-background-jX-7v6oP5ck) |
