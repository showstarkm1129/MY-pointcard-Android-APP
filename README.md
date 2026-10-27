# 周辺ポイントカードアシスタント（Android）

会計前に開くと、付近の店で使えるポイントカードアプリだけが並ぶアプリ。
仕様と経緯は [docs/plan.md](docs/plan.md)。

いまの版（0.1.0）は **登録の土台** だけ。チェーンと「出すアプリ」をスマホ上で素早く登録・編集できる。
付近の店の候補一覧（本来のメイン画面）は次の段階で作る。

## ビルド手順（Android Studio）

1. Android Studio で `File > Open` からこのフォルダ（`C:\Github\pointcard`）を開く
2. Gradle の同期が始まる（Gradle 9.8.1 / AGP 9.4.1 / Kotlin 2.4.21 / compileSdk 37。JDK は Android Studio 同梱のもので動く）
3. Galaxy S26 を USB でつなぎ（開発者オプションで USB デバッグを有効化）、▶ Run

コマンドラインからは次のとおり（`JAVA_HOME` に Android Studio 同梱の JDK を指定する）。

```bash
JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew testDebugUnitTest assembleDebug
```

## 店のデータ（Google Places API）

付近の店は Google Places API（New）の Nearby Search で調べる。キーは `local.properties`（Git に入らない）に書く。

```properties
MAPS_API_KEY=ここにキー
```

キーには次の制限をかけておく。

- アプリケーションの制限：Android アプリ（パッケージ名 `app.pointcard` ＋ 署名の SHA-1）
  - デバッグ版の SHA-1：`E7:38:48:8A:3B:F3:E8:C2:BC:0C:C5:CD:EB:03:0C:EF:D6:92:8B:C7`（この PC の debug.keystore）
  - アプリはリクエストに `X-Android-Package` / `X-Android-Cert` ヘッダーを付けて送る
- API の制限：Places API (New) のみ
- 割り当て：1日あたりのリクエスト数に上限をかけ、予算アラートも設定する

取得する項目は表示名と位置だけ（Nearby Search Pro の範囲）。結果を表示する画面には「Google Maps」の帰属表示を出す。

1回の検索は近い順に20件までしか返らず、駅前では同じビルの飲食店だけで枠が埋まる。
そのため「コンビニ・スーパー・ドラッグストア等」「飲食店」「その他の店」の3種類に分けて並行に検索し、結果を合わせている。
**アプリでの1回の検索 ＝ API 3回** なので、1日の上限は「使いたい検索回数 × 3」で設定する（例：1日30回なら90）。

## 登録の流れ

1. 店の近くで「追加」を押す
2. 「近くの店から入力」→ 半径200m以内の店が近い順に出るので選ぶ
   - 「セブン-イレブン 渋谷道玄坂店」のような店名から支店名を落とした「セブン-イレブン」が名前に入る（必要なら手で直す）
   - すでに登録済みのチェーンには「登録済み」と表示される
3. 「アプリを追加」→ 端末内のアプリから選ぶ。タップした順に番号が付き、その順で表示される
   - ほかのチェーンで使っているアプリ（共通ポイント系など）は先頭にまとまって出る
4. 「保存」

Google に載っていない店は、名前を直接入力すればよい。別名は入力欄に打って Enter（または＋）で追加。

## 画面

| 画面 | 内容 |
|---|---|
| チェーンの登録（起動時） | 登録済みチェーンの一覧。右上メニューから書き出し・読み込み |
| チェーンを追加／編集 | 名前・別名・出すアプリ（↑↓で並べ替え、×で外す）。名前や別名がほかのチェーンと重なると警告 |
| アプリを選ぶ | 端末内アプリの検索付き一覧。複数選択可 |
| 近くの店 | 現在地付近の店の一覧（下から出るシート） |

## データ

- 端末内の `files/chains.json` に1ファイルで保存（数百件程度を想定し、変更のたびに丸ごと書き直す）
- 書き出し・読み込みも同じ形式。読み込みは全体の置き換え
- 保存ファイルが壊れていた場合は `chains.broken-<時刻>.json` に退避してから空の状態で起動する

```json
{
  "version": 1,
  "chains": [
    {
      "id": "…",
      "name": "ファミリーマート",
      "aliases": ["FamilyMart"],
      "apps": [{ "packageName": "…", "label": "ファミペイ" }]
    }
  ]
}
```

照合は「Google の店名に、登録名か別名のどれかが含まれるか」で判定する（`matchChain()`）。比較の前に `normalizeName()` で全角半角・大文字小文字・空白・ハイフンや中黒の違いをならす。複数当たるときは長い名前で当たったチェーンを選ぶ。

## ソースの構成

```
app/src/main/java/app/pointcard/
  PointCardApp.kt          Application。リポジトリを1つ持つ
  data/Model.kt            AppData / Chain / AppRef（保存形式）
  data/Names.kt            名前の正規化、重複チェック、よく使うアプリの集計
  data/ChainRepository.kt  JSON ファイルの読み書き
  apps/InstalledApps.kt    端末内アプリの一覧とアイコン表示
  nearby/NearbyPlaces.kt   現在地の取得と Places API での付近の店の検索
  ui/                      Compose の画面
```

## 次にやること

- 付近の店の候補一覧画面（半径150m、設定で変更可）とアプリ起動
- 店が見つからないときの使用回数順表示（起動回数の記録が必要）
