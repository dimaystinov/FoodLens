# Восстановление дневника

Проверка через [Firebase Auth Emulator](https://firebase.google.com/docs/emulator-suite/connect_auth) и Firestore Emulator. Тест использует отдельный пакет `studio.foodlens.restorecheck` и вымышленную учётную запись. В тестовый APK входят копии клиентских классов с адресами локальных эмуляторов. Код выбора Google-аккаунта и реальные OAuth-данные не используются.

Запустите из корня проекта в отдельном терминале с Firebase CLI, подходящей ему JDK и пустой базой эмуляторов.

```sh
mkdir -p .local/google-test
cp firebase/firestore.rules .local/google-test/
cd .local/google-test
echo '{"firestore":{"rules":"firestore.rules"},"emulators":{"auth":{"port":9194},"firestore":{"port":8186},"ui":{"enabled":false}}}' > firebase.json
firebase emulators:start --only auth,firestore --project demo-foodlens
```

Соберите тест с тем же JDK и кэшем Gradle, что и FoodLens. Установите его на чистый Android Emulator ARM64. Пакет обращается к хосту по адресу 10.0.2.2.

```sh
bash verification/google/build.sh
apk=.local/restorecheck/build/outputs/apk/debug/FoodLens-debug.apk
adb -e install "$apk"
adb -e shell am start -n studio.foodlens.restorecheck/studio.foodlens.RestoreCheck
```

После первого PASS удалите только тестовый пакет Android, оставив Firebase Emulator Suite запущенным. Установка заново проверяет отсутствие локального сеанса и возврат старого дневника через тот же аккаунт при наличии новой гостевой записи.

```sh
adb -e uninstall studio.foodlens.restorecheck
adb -e install "$apk"
adb -e shell am start -n studio.foodlens.restorecheck/studio.foodlens.RestoreCheck --ez second true
```

Ожидается PASS на экране и в журнале RestoreCheck. Между полными прогонами перезапускайте локальные эмуляторы Firebase без импорта документов и удаляйте тестовый пакет.

В версии 0.6.0 тест сохраняет фото, порцию и разметку одним вызовом Cloud.confirmation. Он проверяет частично заполненные КБЖУ, восстановление своего продукта после переустановки с другим порядком локальных классов, повторную загрузку и соответствие индекса в data.yaml.
