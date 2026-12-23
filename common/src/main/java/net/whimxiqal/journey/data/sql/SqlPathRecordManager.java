/*
 * MIT License
 *
 * Copyright (c) whimxiqal
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights to
 * use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
 * the Software, and to permit persons to whom the Software is furnished to do
 * so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
 * INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A
 * PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package net.whimxiqal.journey.data.sql;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.whimxiqal.journey.Cell;
import net.whimxiqal.journey.Journey;
import net.whimxiqal.journey.data.DataAccessException;
import net.whimxiqal.journey.data.PathRecordManager;
import net.whimxiqal.journey.search.ModeType;
import net.whimxiqal.journey.navigation.Path;
import net.whimxiqal.journey.navigation.Step;
import net.whimxiqal.journey.search.DestinationPathTrial;
import net.whimxiqal.journey.util.UUIDUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A generic path record manager for SQL storage.
 */
public class SqlPathRecordManager
    extends SqlManager
    implements PathRecordManager {

  /**
   * General constructor.
   *
   * @param connectionController the connection controller
   */
  public SqlPathRecordManager(SqlConnectionController connectionController) {
    super(connectionController);
  }

  @Override
  public void report(DestinationPathTrial trial,
                     Set<ModeType> modeTypes,
                     long executionTime)
      throws DataAccessException {
    Path path = trial.getPath();
    if (path == null) {
      throw new IllegalArgumentException("The path of he input path trial was not valid."
          + " The input path trial must be successful and have a valid path.");
    }
    if (path.getSteps().isEmpty()) {
      // This is not something we need to report
      return;
    }

    // Delete any previous record if it has the same origin/destination/world and is slower
    List<PathTrialRecord> oldRecords = getRecords(trial.getOrigin(), trial.getDestination());
    for (PathTrialRecord oldRecord : oldRecords) {
      try (Connection connection = getConnectionController().establishConnection()) {
        if (oldRecord.pathCost() <= path.getCost()) {
          continue;
        }
        if (oldRecord.modes().stream().map(PathTrialModeRecord::modeType).toList().containsAll(modeTypes)) {
          // A faster route requiring extra modes cannot replace a walk-only route.
          connection.prepareStatement("DELETE FROM " + SqlManager.CACHED_PATHS_TABLE
                  + " WHERE "
                  + "id = " + oldRecord.id())
              .execute();
        }
      } catch (SQLException e) {
        e.printStackTrace();
        throw new DataAccessException();
      }
    }

    long pathReportId = -1;
    try (Connection connection = getConnectionController().establishConnection()) {
      PreparedStatement statement = connection.prepareStatement(String.format(
              "INSERT INTO %s (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s) "
                  + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?);",
              SqlManager.CACHED_PATHS_TABLE,
              "created",
              "duration",
              "path_length",
              "origin_x",
              "origin_y",
              "origin_z",
              "destination_x",
              "destination_y",
              "destination_z",
              "domain_id"),
          Statement.RETURN_GENERATED_KEYS);

      statement.setTimestamp(1, new Timestamp(System.currentTimeMillis()));
      statement.setInt(2, (int) executionTime);
      statement.setDouble(3, trial.getLength());
      statement.setInt(4, trial.getOrigin().blockX());
      statement.setInt(5, trial.getOrigin().blockY());
      statement.setInt(6, trial.getOrigin().blockZ());
      statement.setInt(7, trial.getDestination().blockX());
      statement.setInt(8, trial.getDestination().blockY());
      statement.setInt(9, trial.getDestination().blockZ());
      statement.setBytes(10, UUIDUtil.uuidToBytes(Journey.get().domainManager().domainId(trial.getDomain())));

      statement.execute();

      try (ResultSet generatedKeys = statement.getGeneratedKeys()) {
        if (generatedKeys.next()) {
          pathReportId = generatedKeys.getLong(1);
        }
      }

    } catch (SQLException e) {
      e.printStackTrace();
      throw new DataAccessException();
    }

    if (pathReportId < 0) {
      throw new DataAccessException("No id found from the inserted path record");
    }
    ArrayList<Step> steps = path.getSteps();
    for (int i = 0; i < steps.size(); i++) {
      Step step = steps.get(i);
      try (Connection connection = getConnectionController().establishConnection()) {
        PreparedStatement statement = connection.prepareStatement(String.format(
            "INSERT INTO %s (%s, %s, %s, %s, %s, %s) "
                + "VALUES (?, ?, ?, ?, ?, ?);",
            SqlManager.CACHED_PATH_CELLS_TABLE,
            "path_id",
            "x", "y", "z",
            "path_index",
            "mode_type"));

        statement.setLong(1, pathReportId);
        statement.setInt(2, step.location().blockX());
        statement.setInt(3, step.location().blockY());
        statement.setInt(4, step.location().blockZ());
        statement.setInt(5, i);
        statement.setInt(6, step.mode().id());
        statement.execute();
      } catch (SQLException e) {
        e.printStackTrace();
        throw new DataAccessException();
      }
    }

    for (ModeType modeType : modeTypes) {
      try (Connection connection = getConnectionController().establishConnection()) {
        PreparedStatement statement = connection.prepareStatement(String.format(
            "INSERT INTO %s (%s, %s) VALUES (?, ?);",
            SqlManager.CACHED_PATH_MODES_TABLE,
            "path_id",
            "mode_type"));

        statement.setLong(1, pathReportId);
        statement.setInt(2, modeType.id());

        statement.execute();
      } catch (SQLException e) {
        e.printStackTrace();
        throw new DataAccessException();
      }
    }

  }

  @Override
  public void truncate() {
    try (Connection connection = getConnectionController().establishConnection()) {
      PreparedStatement statement = connection.prepareStatement(String.format(
          "DELETE FROM %s;",
          SqlManager.CACHED_PATHS_TABLE));
      statement.execute();

      statement = connection.prepareStatement(String.format(
          "DELETE FROM %s;",
          SqlManager.CACHED_PATH_CELLS_TABLE));
      statement.execute();

      statement = connection.prepareStatement(String.format(
          "DELETE FROM %s;",
          SqlManager.CACHED_PATH_MODES_TABLE));
      statement.execute();
    } catch (SQLException e) {
      e.printStackTrace();
      throw new DataAccessException();
    }
  }

  @Override
  public int totalRecordCellCount() {
    try (Connection connection = getConnectionController().establishConnection()) {
      PreparedStatement statement = connection.prepareStatement(String.format(
          "SELECT COUNT(*) FROM %s;",
          SqlManager.CACHED_PATH_CELLS_TABLE));
      ResultSet result = statement.executeQuery();
      if (result.next()) {
        return result.getInt(1);
      } else {
        return 0;
      }
    } catch (SQLException e) {
      e.printStackTrace();
      throw new DataAccessException();
    }
  }

  /**
   * Load complete records for these endpoints, or just the cheapest compatible one when
   * allowedModes is supplied. Keep a single connection even when several searches run at once.
   */
  private List<PathTrialRecord> loadRecords(Cell origin, Cell destination, @Nullable Set<ModeType> allowedModes) {
    if (origin.domain() != destination.domain()) {
      return Collections.emptyList();
    }
    String sql = "SELECT * FROM " + CACHED_PATHS_TABLE
        + " WHERE origin_x = ? AND origin_y = ? AND origin_z = ?"
        + " AND destination_x = ? AND destination_y = ? AND destination_z = ?"
        + " AND domain_id = ? ORDER BY path_length, id DESC";
    try (Connection connection = getConnectionController().establishConnection();
         PreparedStatement paths = connection.prepareStatement(sql);
         PreparedStatement modes = connection.prepareStatement(
             "SELECT mode_type FROM " + CACHED_PATH_MODES_TABLE + " WHERE path_id = ?");
         PreparedStatement cells = connection.prepareStatement(
             "SELECT * FROM " + CACHED_PATH_CELLS_TABLE + " WHERE path_id = ? ORDER BY path_index")) {
      paths.setInt(1, origin.blockX());
      paths.setInt(2, origin.blockY());
      paths.setInt(3, origin.blockZ());
      paths.setInt(4, destination.blockX());
      paths.setInt(5, destination.blockY());
      paths.setInt(6, destination.blockZ());
      // A domain index is process-local. Match the same BINARY(16) UUID used by report().
      paths.setBytes(7, UUIDUtil.uuidToBytes(Journey.get().domainManager().domainId(origin.domain())));

      List<PathTrialRecord> matches = new ArrayList<>();
      try (ResultSet rows = paths.executeQuery()) {
        while (rows.next()) {
          PathTrialRecord record = extractRecord(rows);
          if (!readModes(record, modes, allowedModes) || !readCells(record, cells, origin, destination)) {
            continue;
          }
          matches.add(record);
          if (allowedModes != null) {
            break;
          }
        }
      }
      return matches;
    } catch (SQLException e) {
      e.printStackTrace();
      return Collections.emptyList();
    }
  }

  private boolean readModes(PathTrialRecord record, PreparedStatement modes,
                            @Nullable Set<ModeType> allowedModes) throws SQLException {
    modes.setLong(1, record.id());
    try (ResultSet rows = modes.executeQuery()) {
      while (rows.next()) {
        ModeType mode = ModeType.get(rows.getInt("mode_type"));
        if (mode == null || (allowedModes != null && !allowedModes.contains(mode))) {
          return false;
        }
        record.modes().add(new PathTrialModeRecord(record, mode));
      }
    }
    return true;
  }

  private boolean readCells(PathTrialRecord record, PreparedStatement cells,
                            Cell origin, Cell destination) throws SQLException {
    // A cache writer can still be inserting the steps. Never return a walk that ends partway.
    Set<ModeType> recordedModes = EnumSet.noneOf(ModeType.class);
    record.modes().forEach(m -> recordedModes.add(m.modeType()));
    cells.setLong(1, record.id());
    try (ResultSet rows = cells.executeQuery()) {
      while (rows.next()) {
        int index = rows.getInt("path_index");
        ModeType mode = ModeType.get(rows.getInt("mode_type"));
        if (index != record.cells().size() || mode == null) {
          return false;
        }
        if (index == 0 ? mode != ModeType.NONE : mode == ModeType.NONE || !recordedModes.contains(mode)) {
          return false;
        }
        record.cells().add(new PathTrialCellRecord(record, rows.getInt("x"), rows.getInt("y"),
            rows.getInt("z"), index, mode));
      }
    }
    return !record.cells().isEmpty()
        && record.cells().getFirst().toCell().equals(origin)
        && record.cells().getLast().toCell().equals(destination);
  }

  @Override
  public @NotNull List<PathTrialRecord> getRecords(Cell origin, Cell destination) {
    return loadRecords(origin, destination, null);
  }

  @Override
  public @Nullable PathTrialRecord getRecord(Cell origin, Cell destination, Set<ModeType> modeTypes) {
    List<PathTrialRecord> records = loadRecords(origin, destination, modeTypes);
    return records.isEmpty() ? null : records.getFirst();
  }

  @Override
  public @Nullable Path getPath(Cell origin, Cell destination, Set<ModeType> modeTypes) {
    PathTrialRecord record = getRecord(origin, destination, modeTypes);
    if (record == null) {
      return null;
    }
    List<Step> steps = new ArrayList<>(record.cells().size());
    Cell previous = origin;
    for (PathTrialCellRecord step : record.cells()) {
      Cell cell = step.toCell();
      steps.add(new Step(cell, previous.distanceTo(cell), step.modeType()));
      previous = cell;
    }
    return new Path(origin, steps, record.pathCost());
  }

  @Override
  public boolean containsRecord(Cell origin, Cell destination, Set<ModeType> modeTypes) {
    return getRecord(origin, destination, modeTypes) != null;
  }

  private PathTrialRecord extractRecord(final ResultSet resultSet) throws SQLException {
    return new PathTrialRecord(
        resultSet.getLong("id"),
        resultSet.getDate("created"),
        resultSet.getLong("duration"),
        resultSet.getDouble("path_length"),
        resultSet.getInt("origin_x"),
        resultSet.getInt("origin_y"),
        resultSet.getInt("origin_z"),
        resultSet.getInt("destination_x"),
        resultSet.getInt("destination_y"),
        resultSet.getInt("destination_z"),
        Journey.get().domainManager().domainIndex(UUIDUtil.bytesToUuid(resultSet.getBytes("domain_id"))),
        new ArrayList<>(),
        new ArrayList<>()
    );
  }

}
