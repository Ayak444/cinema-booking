# 電影院訂票與訂單管理系統

單館電影院的 Java 17 桌面專案。使用 Swing 操作場次、選位和訂單，透過 SQLite 保留場次與成交資料。

## 執行

在專案目錄以 JDK 17 與 Maven 執行。

```sh
mvn clean verify
java -jar target/cinema-booking-1.0.0.jar
```

已有 JAR 時，可直接用第二行啟動。JAR 已包含 SQLite JDBC。操作資料預設寫入專案目錄下的 `data/cinema.db`，關閉後再開啟會讀取同一份資料庫。若明天沒有場次，啟動時會提供可操作的展示場次。日期與售票規則以臺北時間計算。

要在獨立的展示資料庫操作，可用下列指令在 `-jar` 前指定路徑。

```sh
java -Dcinema.db=data/demo.db -jar target/cinema-booking-1.0.0.jar
```

## 操作

| 功能 | 操作與規則 |
|---|---|
| 場次排程 | 以電影長度排定放映時段。同廳時段可相接，重疊會被拒絕。未開演且無訂單紀錄的場次可改期或撤下。 |
| 場次查詢 | 依日期、電影和可訂狀態過濾，並顯示每場的剩餘座位。 |
| 座位選取 | 在座位圖手動選 1–6 席，或取得靠近中央的同排連座。 |
| 票價試算 | 全票 NT$300，學生票 NT$250。12:00 前開演的全票每張折 NT$30。每席可各自選票種。 |
| 確認訂票 | 確認場次、時間與座位後產生訂單編號。遇到場次更改或座位售出時，當筆訂單會整筆拒絕。 |
| 訂單查詢 | 以完整編號查詢，或以放映起迄日與狀態篩選。在同一畫面可查放映日的訂單分布、售出席次與應收金額。 |
| 取消訂單 | 距離開演至少 30 分鐘可整筆取消。系統保留成交明細並釋出全部席位。 |

## 專案內容

- `src/main/java/tw/cinema` 包含 Swing 畫面、領域模型、服務與 SQLite 存取。
- `src/test/java/tw/cinema` 包含 JUnit 單元測試、SQLite 整合測試與無視窗的 Swing 操作測試。
- `target/surefire-reports` 包含 JUnit 執行結果。
- [JaCoCo HTML 報告](target/site/jacoco/index.html) 含行、分支與未覆蓋位置。
- [PMD HTML 報告](target/reports/pmd.html) 含預設規則的靜態分析結果，XML 在 `target/pmd.xml`。
- [MetricsReloaded CSV](docs/metrics-reloaded.csv) 保留 IntelliJ 正式程式碼的原始度量。
- [測試與成果報告](docs/測試與成果報告.md) 含測試設計、缺陷紀錄、畫面與口頭展示流程。
