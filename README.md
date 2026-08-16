## 跑某一個微服務
```
./gradlew :services:order-service:bootRun
```

## 打包某一個服務
```
 ./gradlew :services:order-service:bootJar
```

## CI 用（標準）
```
 ./gradlew build
```


## DB
```
  POSTGRES_USER: merdeleine
  POSTGRES_PASSWORD: merdeleine_pw
  POSTGRES_DB: postgres
```

## NewebPay

付款與退款串接設定、端點及資料庫 migration 請參考
[`docs/NEWEBPAY_INTEGRATION.md`](docs/NEWEBPAY_INTEGRATION.md)。

付款優先於開團門檻的 Kafka 順序、重試、逾期與未成團退款流程請參考
[`docs/KAFKA_PAYMENT_FLOW.md`](docs/KAFKA_PAYMENT_FLOW.md)。


## Email
### spring-boot-test
```
  for testing:
  
  EMAIL_HOST: smtp.gmail.com
  EMAIL_PORT: 587
  EMAIL_USERNAME: your-smtp-account@example.com
  EMAIL_PASSWORD: your-smtp-app-password
```
