# 通知样本

规则测试（`core/src/test/.../SampleNotificationsTest.kt`）会读这里所有 `.json` 文件，用 `app/src/main/assets/rules/` 里的规则解析，再和 `expect` 比较。

**只放真实通知的原文**（从 app 调试页「复制为样本 JSON」得到），金额和个人信息打码，但格式不能改。

## 格式

`samples/notifications/<来源 id>/<任意名字>.json`：

```json
{
  "packageName": "com.revolut.revolut",
  "title": "通知标题原文",
  "text": "通知正文原文",
  "bigText": null,
  "expect": {
    "amount": "123.45",
    "currency": "DKK",
    "merchant": "商户名",
    "direction": "expense"
  },
  "note": "收到于 2027-01-03；金额已打码"
}
```

- `amount` 用点做小数点、不带千位分隔（`1234.56`），和通知里的写法无关。
- `merchant` 规则取不到商户时写 `null` 或省略。
- `card`（可选）：规则用 `card` 分组取卡名时写上，例如 `"Revolut Mastercard ••1234"`；不写就不检查。
- `direction`：`expense`（支出）或 `income`（收入），小写，和规则文件一样；省略即支出。
- `expect` 为 `null`：这条**不应该**被识别成交易（营销、失败的付款、验证码等），用来防止误识别。

## 打码

把数字换成别的数字，位数和符号保持不变：`kr. 1.234,56` → `kr. 9.876,54`，`¥58.00` → `¥12.00`。
商户名如果涉及隐私可以换成同样语言、差不多长度的名字。卡号尾号、姓名、余额要换掉。


# 截图样本

截图识别（`core/.../ScreenshotParser.kt`）的样本放 `samples/screenshots/<来源 id>/<任意名字>.json`（来源 id：`alipay`、`wechat`、`unknown`）。

在 app 里分享截图给 Veksel，识别结果页点「复制识别结果为样本」（没认出时是「复制为样本」）。复制出来的是 OCR 认出的每一行文字和位置，**不含图片**；数字已经按通知样本同样的规则打码（时间日期保留）。提交前：

1. 检查文字里有没有真人名字、手机号、地址，有就改成别的；
2. 把 `expect` 改成这张图**应该**认出的结果（复制时填的是当时认出的，可能是错的）。

现在的解析是通用的（不针对某个 app 的版面）；有了真实样本以后再按 app 加专门的解析和测试。
