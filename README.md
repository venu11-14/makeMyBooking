# makeMyBooking

**Hotel, Restaurant, Bus & Train Reservation System**

*Book your stay, table, and tickets in one place.*

The first milestone is hotel booking. One Spring Boot application serves the HTML, CSS, and JavaScript frontend and connects to MySQL. The app opens on the sign-in page. Personal accounts can browse hotels and book rooms, and business accounts manage the listings they create.

## Run locally

Use Java 17 or later, Maven, and MySQL 8. Open MySQL Workbench as a local database administrator and create a database and application user. Replace the example password before running this SQL.

```sql
CREATE DATABASE reservations CHARACTER SET utf8mb4;
CREATE USER 'reservations'@'localhost' IDENTIFIED BY 'replace-with-a-local-password';
GRANT CREATE, REFERENCES, SELECT, INSERT, UPDATE
  ON reservations.* TO 'reservations'@'localhost';
```

From PowerShell in the project folder, set the value to the same password and start the application.

```powershell
$env:DB_PASSWORD = 'replace-with-a-local-password'
mvn spring-boot:run
```

If you use Spring Tools, import the folder as an existing Maven project, set `DB_PASSWORD` in the run configuration's environment, and run the `Reservations` class as a Spring Boot app. Set `DB_URL` and `DB_USER` if your database uses different settings. The app initializes its tables at startup.

Open [http://localhost:8081](http://localhost:8081). Set `SERVER_PORT` to use a different port.

## Enable sign-up email verification

Configure the following environment variables in the same Spring Boot launch that has the MySQL settings. Use credentials for the SMTP sender account. Guests can receive the code at Gmail or another email address.

| Variable | Value |
|---|---|
| `SPRING_MAIL_HOST` | Your SMTP provider's server |
| `SPRING_MAIL_PORT` | Your SMTP provider's port |
| `SPRING_MAIL_USERNAME` | SMTP username |
| `SPRING_MAIL_PASSWORD` | SMTP password or provider-issued credential |
| `APP_MAIL_FROM` | A sender address authorized by your SMTP provider |

The SMTP configuration defaults to authentication and required STARTTLS. For a local test mail server that does not use either, set `APP_MAIL_SMTP_AUTH=false` and `APP_MAIL_STARTTLS=false`.

New registrations require email verification. The code expires after two minutes, resends are available after two minutes and 30 seconds, and the fifth send starts a 15-minute cooldown. Existing accounts can continue signing in.

On Sign In, **Forgot password?** opens password recovery. Enter the registered email address, verify the reset OTP, and enter and confirm a new password. Password resets use the same delivery settings and resend limits as registration, with a separate code.

## Try the first milestone

1. Register a Business Account and sign in. Add a fictional hotel in Hyderabad. Enter a description and, optionally, an HTTPS photo URL you have permission to use.
2. Add a room with a guest capacity and nightly price in INR.
3. In a private browser window, register and sign in with a separate Personal Account. Search Hyderabad for future dates, select the hotel, and book the room.
4. Check the confirmation number and total in **My Bookings**. Refresh the owner's **Business Dashboard** to see the same reservation.
5. Search again for overlapping dates. The room should be unavailable. Cancel from **My Bookings** before the arrival date and search again to see the room return.

The first version supports one optional cover photo per hotel, stays of up to 30 nights, and payment at the property. Planned features include photo galleries, listing edits, restaurant reservations, bus tickets, and train tickets.

## Push to GitHub

Create an empty repository named `makeMyBooking` on GitHub. Leave the README, license, and gitignore initialization options unchecked. Open a terminal in the `makeMyBooking` folder that contains this README and its own `pom.xml`, then run:

```powershell
git init -b main
git add .
git status --short
git commit -m "Initial makeMyBooking project"
git remote add origin https://github.com/YOUR-USERNAME/makeMyBooking.git
git push -u origin main
```

Replace `YOUR-USERNAME` with your GitHub username. Before committing, confirm the staged files contain source code and documentation only. Keep MySQL passwords and SMTP credentials in the local launch environment.
