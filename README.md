# PrintForge Web

Вебсервіс для майстерні 3D-друку. Клієнт подає замовлення й відстежує стан. Оператор призначає сумісний принтер, веде залишки матеріалів і закриває роботи. Друк представлений змінами стану завдання в системі.

Огляд оператора показує стан принтерів і готовність замовлень до запуску. Якщо старт заблоковано, у черзі видно причину й можна відкрити відповідне замовлення. У картці є журнал подання, редагування, запуску, завершення та скасування, з часом і виконавцем для нових подій.

Технології — Java 21, Spring Boot 4.1.3, Thymeleaf, Spring Data JPA, PostgreSQL 18, Flyway, Spring Security та OpenAPI.

## Запуск через Docker Compose

1. Скопіюйте `.env.example` у `.env`. Задайте `POSTGRES_PASSWORD` для бази та `PRINTFORGE_DEMO_PASSWORD` для демонстраційних акаунтів. Для BCrypt пароль має містити від 8 до 72 байтів UTF-8.
2. Виконайте `docker compose up --build`. Міграції застосуються після готовності PostgreSQL.
3. Відкрийте [PrintForge](http://localhost:8080/), [Swagger UI](http://localhost:8080/swagger-ui.html) або [health](http://localhost:8080/actuator/health).

| Роль | Логін | Електронна пошта | Доступ |
| --- | --- | --- | --- |
| Оператор | `Admin1` | `operator@printforge.test` | Загальна черга, принтери, матеріали й керування завданням друку |
| Клієнт | `Client1` | `client@printforge.test` | Подання, редагування й перегляд власних замовлень |
| Другий клієнт | `Client2` | `client2@printforge.test` | Окремий набір замовлень, щоб перевірити розмежування доступу |

У локальному Docker Compose усі три акаунти використовують `PRINTFORGE_DEMO_PASSWORD`. Увійти можна за логіном або електронною поштою. Демонстраційні облікові записи та дані створюються лише в профілі `dev`.

## Запуск із Maven

Установіть JDK 21, задайте `JAVA_HOME` і створіть порожню базу `printforge` у PostgreSQL. Для застосунку використовуйте окремого користувача з доступом до цієї бази та правом створювати об’єкти в схемі. У PowerShell 7:

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/printforge'
$env:DB_USER = 'printforge'
$env:DB_PASSWORD = Read-Host 'Пароль PostgreSQL' -MaskInput
$env:PRINTFORGE_DEMO_PASSWORD = Read-Host 'Пароль демонстраційних акаунтів' -MaskInput
.\mvnw.cmd spring-boot:run
```

На Linux/macOS запустіть `./mvnw spring-boot:run` із тими самими змінними оточення. `SERVER_PORT` задає порт прямого запуску. Для взаємодії лише з локальним браузером можна задати `SERVER_ADDRESS=127.0.0.1`.

Для профілю `prod` установіть `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`, `DB_USER` і `DB_PASSWORD`. Задайте оператору `PRINTFORGE_OPERATOR_EMAIL` і `PRINTFORGE_OPERATOR_PASSWORD`, а клієнту `PRINTFORGE_CUSTOMER_EMAIL` і `PRINTFORGE_CUSTOMER_PASSWORD`, якщо потрібні початкові акаунти. Після входу оператор створює принтери, матеріали й указує їхню сумісність. На сервері використовуйте HTTPS із довіреним зворотним проксі. Профіль `prod` призначений для окремої чистої бази.

## Сценарій

1. Клієнт створює замовлення на певний матеріал і вказує його масу в грамах. Сума дорівнює масі в кілограмах, помноженій на ціну за кілограм, з округленням до копійок на момент оформлення.
2. Оператор відкриває замовлення у черзі й вибирає вільний сумісний принтер. Якщо запасу бракує, замовлення залишається у черзі. Під час успішного запуску матеріал списується один раз.
3. Оператор закриває завдання й звільняє принтер. Якщо активний друк скасовано, уже витрачений матеріал залишається списаним.

Сумісність принтерів і матеріалів задається через проміжну таблицю. Запуск друку блокує рядки замовлення, матеріалу та принтера в межах транзакції. Унікальний частковий індекс PostgreSQL додатково обмежує кількість активних завдань для принтера.

Під час редагування матеріалу форма передає поточну версію запису. Якщо за цей час матеріал списали або відредагували, оператор бачить повідомлення й повторно відкриває картку. API повертає `version` у даних матеріалу. Передайте її в `PUT`, щоб отримати `409` у разі застарілої версії.

## API

У Swagger UI виберіть **Authorize**, щоб користуватися HTTP Basic. JSON-запити зі зміною даних приймають `Content-Type: application/json`. Для `cancel` і `complete` передайте порожній об’єкт `{}`.

Для Postman імпортуйте [колекцію запитів](docs/PrintForge.postman_collection.json), заповніть змінну `demoPassword` і за потреби змініть `baseUrl`. Колекція видаляє створене нею тестове замовлення в кінці перевірки.

| Ресурс | Операції |
| --- | --- |
| `/api/orders` | `GET` з `q`, `status`, `page` (від 0) та `size`; `POST` |
| `/api/orders/{id}` | `GET`, `PUT`, `DELETE` |
| `/api/orders/{id}/cancel` | `POST` |
| `/api/orders/{id}/job` | `GET` |
| `/api/orders/{id}/job/start`, `/api/orders/{id}/job/complete` | `POST` для оператора |
| `/api/materials`, `/api/materials/{id}` | `GET` для обох ролей; `POST`, `PUT`, `DELETE` для оператора |

## Автоматичні тести

```powershell
.\mvnw.cmd test
```

JUnit і Mockito перевіряють правила черги. `@DataJpaTest` із H2 перевіряє JPQL, видимість, пагінацію й запити про зайнятість. `@WebMvcTest` перевіряє валідацію, коди відповіді, Basic-автентифікацію, ролі й CSRF вебформ. Для перевірки PostgreSQL-міграцій запустіть застосунок на чистій PostgreSQL.

Після публікації гілки `main` GitHub Actions запускає Maven-тести й перевіряє запуск контейнерів із PostgreSQL, сторінку входу та REST API.

## Хостинг демоверсії

[Розгорнути в Render](https://render.com/deploy?repo=https%3A%2F%2Fgithub.com%2FStaS228-M%2Fprintforge-web) можна з конфігурації `render.yaml`. Render створює окремі паролі в розділі Environment вебсервісу. `PRINTFORGE_DEMO_OPERATOR_PASSWORD` відповідає логіну `Admin1`, `PRINTFORGE_DEMO_CLIENT_PASSWORD` — `Client1`, `PRINTFORGE_DEMO_CLIENT2_PASSWORD` — `Client2`. Ці значення діють після перезапусків і нових розгортань.

Blueprint описує безплатні вебсервіс і PostgreSQL 18. У цій конфігурації сайт засинає після 15 хвилин без запитів, а база діє 30 днів. Для постійної роботи на Render змініть тариф вебсервісу й бази на платний. [Умови безплатного плану](https://render.com/docs/free)

Шрифти поширюються за SIL Open Font License. [Manrope](src/main/resources/static/fonts/OFL-Manrope.txt) · [Sofia Sans Condensed](src/main/resources/static/fonts/OFL-SofiaSansCondensed.txt)

