/*
 This file is part of Airsonic.

 Airsonic is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 Airsonic is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.

 You should have received a copy of the GNU General Public License
 along with Airsonic.  If not, see <http://www.gnu.org/licenses/>.

 Copyright 2026 (C) Airsonic Authors
 */
package org.airsonic.player.spring.migrations;

import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.statement.core.DropUniqueConstraintStatement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DropConstraintWithoutNameTest {

    private Connection connection;
    private Database database;
    private DropConstraintWithoutName change;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:hsqldb:mem:dropconstraint", "sa", "");
        execute("create table media_file (path varchar(100))");
        execute("create schema other");
        execute("create table other.media_file (path varchar(100), constraint zz_other unique (path))");
        database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
        change = new DropConstraintWithoutName();
        change.setTableName("media_file");
        change.setColumns("path");
        change.setConstraintType("unique");
    }

    @AfterEach
    void tearDown() throws SQLException {
        execute("shutdown");
        connection.close();
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    @Test
    void theConstraintOfTheOwnSchemaIsDropped() throws Exception {
        execute("alter table media_file add constraint aa_own unique (path)");

        DropUniqueConstraintStatement statement = (DropUniqueConstraintStatement) change.generateStatements(database)[0];

        assertEquals("AA_OWN", statement.getConstraintName());
    }

    @Test
    void constraintsOfOtherSchemasAreNotFound() {
        assertThrows(CustomChangeException.class, () -> change.generateStatements(database));
    }
}
