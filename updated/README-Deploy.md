# Deploy Shri Balaji Mini Transport on Render

1. Extract the ZIP. In your GitHub repository, add the extracted files and folders, including `Dockerfile`, `pom.xml`, and `src`. Keep the Dockerfile at the repository root.
2. In Render, create a Postgres database and a Web Service in the same region. Connect the Web Service to the GitHub repository and choose **Docker** as the runtime.
3. In the Web Service's **Environment** page, set the values below before the first successful deploy.

| Variable | Value |
| --- | --- |
| `DB_URL` | `jdbc:postgresql://INTERNAL_HOST:5432/DATABASE_NAME`. Use the internal hostname and database name from the Render database's Connect menu. |
| `DB_USER` | Render Postgres username |
| `DB_PASSWORD` | Render Postgres password |
| `OWNER_USERNAME` | Your father's login name |
| `OWNER_PASSWORD` | A new, unique password for your father |
| `REMEMBER_ME_KEY` | A separate, long random secret |

Enter secrets in Render. Keep them out of GitHub. Use a new database password for the hosted setup and rotate any old passwords that appeared in a screenshot or were previously shared.

4. Deploy and wait for the service to go live. Add `/login` to the Render HTTPS URL for your father and `/customer.html` for customers.
5. Before sharing the link, open it in an incognito window. Check that `/owner.html` requires sign-in, submit a sample request from the customer page, then sign in and confirm it appears. Add a sample owner order, reload to confirm it persists, update its payment, generate a report, and sign out.

The hosted database starts empty. To bring your existing local records over, plan a separate PostgreSQL backup and restore before using the hosted site for real orders. On startup, the app creates the bookings, clients, drivers, and vehicles tables. The separate `sbmt-order-tracking.sql` file adds the pgAdmin reporting table if you need it. Apply that script as the same PostgreSQL role the hosted app uses so its trigger can update the tracking table.

The new directory starts empty. In the owner portal, open **Drivers & Vehicles** and add the real vehicle first. Then add the driver and select that vehicle registration. Use **Client Management** to add real clients.
