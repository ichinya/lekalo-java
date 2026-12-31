# lekalo-java

Определяет Maven и Gradle по именам манифестов. Каталог с settings.gradle или settings.gradle.kts становится корнем Gradle workspace. Сервис передаёт наблюдения в `lekalo init --adopt`.

## Сборка

Для проверки нужен JDK 21. Для запуска через Lekalo установите GraalVM 21
с `native-image`, компилятор C и заголовки zlib. Изолированный процесс
получает отдельный исполняемый файл без каталога JVM.

```sh
javac -encoding UTF-8 -d . services/lekalo-java-discovery.java test/DiscoveryTest.java
java DiscoveryTest
native-image --no-fallback -Ob -march=compatibility -cp . -o lekalo-java-discovery JavaDiscovery
```

Скопируйте `lekalo-java-discovery` в каталог из `PATH`. В `lekalo.yaml`
выберите пакет или укажите команду `lekalo-java-discovery` непосредственно.

```yaml
schema: lekalo/runtime-config/v1
services:
  discovery/java: gh/ichinya/lekalo-java
```

Выполните `lekalo runtime lock`, `lekalo runtime check` и `lekalo init --adopt --dry-run`.
После замены исполняемого файла обновите блокировку. Операции `discovery.describe`
и `discovery.inspect` используют только переданные хостом имена файлов.
