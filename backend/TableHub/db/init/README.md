# Database bootstrap

Put the schema script here as `01-schema.sql`; Docker runs it automatically the first time the MySQL
container starts with an empty volume.

The schema is currently created by hand on K2's machine (database `project_sem4`) and nobody has committed it yet.
Export it once and commit the result:

```
mysqldump -u root -p --no-data --skip-comments --skip-add-drop-table project_sem4 > backend/TableHub/db/init/01-schema.sql
```
