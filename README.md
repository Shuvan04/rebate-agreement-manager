# Rebate and Price Agreement Manager

A web app for a software firm that sells licences and cloud subscriptions through reseller partners and owes them yearly rebates. It keeps the agreements, imports the sales, works out each rebate with a Groovy script, and shows the margin left after paying it. Java 21, Groovy, Spring Boot, Thymeleaf, MySQL, JSON REST API.

## The problem

A software firm sells licences and cloud subscriptions through reseller partners, along with a few devices such as routers. To encourage bigger orders, it signs a yearly agreement with each partner: the more software they buy in the year, the higher the rebate the firm owes them.

The finance team works these rebates out in spreadsheets, using sales files exported from the billing system. That causes five problems:

| Problem | What this app does |
| --- | --- |
| Agreement terms are spread over emails and spreadsheets | Keeps the partner, products, dates and rebate levels in one place |
| Sales files contain wrong dates, unknown products and repeated invoices | Imports the good rows, lists each bad row with its line and reason, and skips invoices already stored |
| "3% above ₹10 lakh" can be read in two ways, and the answers are far apart | Makes each agreement name its rebate type, and compares the types side by side |
| Rebates get promised without anyone checking them | Pays only on approved agreements, and never lets two of them cover the same sale |
| A sale looks profitable until the rebate is paid | Reports the profit and margin left after the rebate |

## The data

| Data | What it holds | Where it comes from |
| --- | --- | --- |
| Partners (`customers`) | The resellers who buy from the firm | Demo data |
| Products | Licences, subscriptions and devices, with what each costs the firm | Demo data |
| Agreements | Partner, products, start and end dates, rebate type, levels, status and history | Entered in the app |
| Sales | Invoice number, date, product, partner, quantity and unit price | CSV file from the billing system |

A CSV file needs the columns `sale_ref,sold_on,product,customer,quantity,unit_price`. Partners and products are matched by name. Each sale keeps a copy of the product's cost on the day it was imported, so a later cost change does not rewrite old profits. `samples/sales.csv` has seven good rows and three bad ones to try.

## How a rebate is worked out

The example levels are 0% up to ₹5 lakh, 2% from ₹5 to ₹10 lakh, and 3% above that. A partner buys ₹12,00,000 in the year.

| Rebate type | Working | Rebate |
| --- | --- | --- |
| Top rate on everything | 3% of ₹12,00,000 | ₹36,000 |
| Each rate on its own part | 2% of ₹5,00,000 + 3% of ₹2,00,000 | ₹16,000 |

A level starts once sales go **above** its amount, so exactly ₹10,00,000 still earns 2%. With the top rate, one more rupee then lifts the rebate from ₹20,000 to ₹30,000. With each rate on its own part, it grows by 3 paise.

Only sales of the agreement's products, to that partner, from the start date to the end date count.

## Run it

You need JDK 21 or newer, Maven and a running MySQL 8 or newer.

```bash
mvn spring-boot:run
```

Then open http://localhost:8081. The app creates the `rebates` database with demo partners, products and two draft agreements the first time it runs. To see the whole flow, import `samples/sales.csv`, submit and approve both agreements, then open the report.

Set `DB_URL`, `DB_USER` and `DB_PASSWORD` if your MySQL differs from `localhost:3306`, `root`, no password. Set `PORT` if 8081 is busy.

Without a password there is no login, and the app only accepts connections from your own computer.

## Change or add a rebate rule

Each file in `rules/` is one rebate type. The app reads a script again when it changes, so you can edit one while the app runs. This is a complete rule:

```groovy
// Flat rate: The first level's rate on all sales.
sales * levels.first().percent / 100
```

- The first line gives the title and description shown in the app.
- `sales` is what the partner bought. `levels` is the list of levels, lowest first, each with `from` and `percent`.
- The last value is the rebate. The app rounds it to 2 decimals and refuses anything below 0 or above the sales.

Add test cases for a new rule to `RebateRulesTest`; the build fails if a rule has none. Rule scripts can do anything the app can, so only let people you trust edit that folder. `RULES_DIR` points the app at a different one.

## Approval

A **draft** can be edited and submitted. A **submitted** agreement can be approved, or rejected with a reason. A **rejected** one can go back to draft. An **approved** one can't change. Approval is refused when another approved agreement already covers the same partner, product and dates.

## REST API

| Request | Result |
| --- | --- |
| `GET /api/agreements`, `GET /api/agreements/{id}` | Agreements with their products and levels |
| `POST /api/agreements`, `PUT /api/agreements/{id}` | Create a draft, or change one |
| `POST /api/agreements/{id}/submit` | Also `approve`, `reject` (needs `{"note": "why"}`) and `reopen` |
| `POST /api/sales` | Import a CSV file |
| `GET /api/report` | Rebate owed and margin left |
| `GET /api/rules` | Rebate types found in `rules/` |

```bash
curl -H 'Content-Type: text/csv' --data-binary @samples/sales.csv http://localhost:8081/api/sales
```

## Tests

```bash
mvn verify
```

`RebateRulesTest` checks every rule at and around each level. `AppTest` runs the whole app against MySQL, in a separate `rebates_test` database that it empties before every test; set `TEST_DB_URL` to use another. `LoginTest` starts the app with a password and checks that nothing opens without it. On every push, GitHub Actions runs them all, then builds the Docker image and checks that it works.

## Login

Setting `APP_PASSWORD` (at least 12 characters) turns on the login for every page and the API. `APP_USER` defaults to `admin`. A login lasts 7 days and survives restarts, because its cookie is signed with a key kept in MySQL. Changing the password logs everyone out. API clients send the same details with each request: `curl -u admin https://.../api/report`. The app refuses to start without a password when other computers could reach it.

## Put it online

The `Dockerfile` runs the app on any host that supports Docker. For [Railway](https://railway.com), which can also run MySQL:

1. Create a project and add a **MySQL** database. One database server can hold several apps, so an existing one works too.
2. Add a service from this GitHub repository.
3. Give that service these variables, plus `APP_PASSWORD`:

   ```
   DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/rebates?createDatabaseIfNotExist=true
   DB_USER=${{MySQL.MYSQLUSER}}
   DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}
   APP_USER=admin
   ```

4. In the service's **Settings**, set the builder to **Dockerfile** and the healthcheck path to `/login`, turn on **Serverless** so it sleeps when idle, and generate a domain.

The rules are part of the image, so changing one online means pushing it to GitHub and deploying again.
