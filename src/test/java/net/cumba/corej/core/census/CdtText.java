package net.cumba.corej.core.census;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Line-level edits of a {@code .cdt} scenario text that keep every other byte of the file — the
 * route scenario writer's toggles and the route sensitivity arms ({@code PLAN-corej-route-coverage}
 * section 3 (d) 2 and 5). A block is {@code dataset NAME …}, its {@code col} lines, the {@code ---}
 * separator, its pipe-delimited data rows (up to the next {@code ---}, the next {@code dataset}
 * header or the end); comments and blank lines are kept where they are. A cell is split on an
 * unquoted {@code |} ({@code "a|b"} stays one cell); the all-missing row {@code .} stays
 * all-missing whatever the columns.
 */
public final class CdtText
{

    /**
     * One dataset block's line indices.
     *
     * @param name
     *            the dataset name as written
     * @param header
     *            the {@code dataset} line
     * @param cols
     *            the {@code col} lines, in declared order
     * @param separator
     *            the {@code ---} line after the columns
     * @param rows
     *            the data-row lines
     */
    public record Block(String name, int header, List<Integer> cols, int separator,
            List<Integer> rows)
    {

        /** Copies the index lists. */
        public Block
        {
            cols = List.copyOf(cols);
            rows = List.copyOf(rows);
        }
    }

    /** The all-missing row: one SAS missing value per column. */
    static final String ALL_MISSING = ".";

    private CdtText()
    {
    }


    /**
     * The text's lines ({@code \n}-split, a trailing empty line kept so a join restores the text).
     *
     * @param aText
     *            the text
     * @return a mutable line list
     */
    public static List<String> lines(String aText)
    {
        return new ArrayList<>(Arrays.asList(aText.split("\n", -1)));
    }


    /**
     * Every dataset block of the text.
     *
     * @param aLines
     *            the lines ({@link #lines})
     * @return the blocks, in file order
     */
    public static List<Block> blocks(List<String> aLines)
    {
        List<Block> out = new ArrayList<>();
        int i = 0;
        while (i < aLines.size())
        {
            String l = aLines.get(i).trim();
            if (!l.startsWith("dataset ") && !l.equals("dataset"))
            {
                i++;
                continue;
            }
            String[] head = l.split("\\s+", -1);
            String name = head.length > 1 ? head[1] : "";
            int header = i;
            List<Integer> cols = new ArrayList<>();
            i++;
            while (i < aLines.size() && !aLines.get(i).trim().equals("---"))
            {
                if (aLines.get(i).trim().startsWith("col "))
                {
                    cols.add(i);
                }
                i++;
            }
            int sep = i;
            List<Integer> rows = new ArrayList<>();
            i++;
            while (i < aLines.size())
            {
                String r = aLines.get(i).trim();
                if (r.equals("---") || r.startsWith("dataset "))
                {
                    break;
                }
                if (!r.isEmpty() && !r.startsWith("#"))
                {
                    rows.add(i);
                }
                i++;
            }
            if (i < aLines.size() && aLines.get(i).trim().equals("---"))
            {
                i++;
            }
            out.add(new Block(name, header, cols, sep, rows));
        }
        return out;
    }


    /**
     * The block of a dataset, by name (case-insensitive), or null.
     *
     * @param aLines
     *            the lines
     * @param aDataset
     *            the dataset name
     * @return the block, or null when the text has none
     */
    public static @Nullable Block block(List<String> aLines, String aDataset)
    {
        for (Block b : blocks(aLines))
        {
            if (b.name().equalsIgnoreCase(aDataset))
            {
                return b;
            }
        }
        return null;
    }


    /**
     * A {@code col} line's column name.
     *
     * @param aColLine
     *            the line
     * @return the name
     */
    public static String colName(String aColLine)
    {
        String[] f = aColLine.trim().split("\\s+", -1);
        return f.length > 1 ? f[1] : "";
    }


    /**
     * The column names of a block, in declared order.
     *
     * @param aLines
     *            the lines
     * @param aBlock
     *            the block
     * @return the names
     */
    public static List<String> columns(List<String> aLines, Block aBlock)
    {
        List<String> out = new ArrayList<>();
        aBlock.cols().forEach(i -> out.add(colName(aLines.get(i))));
        return out;
    }


    /**
     * The cells of a data row: split on an unquoted {@code |}, each trimmed, quotes kept.
     *
     * @param aRow
     *            the row line
     * @return the cells
     */
    public static List<String> cells(String aRow)
    {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < aRow.length(); i++)
        {
            char c = aRow.charAt(i);
            if (c == '"')
            {
                quoted = !quoted;
            }
            if (c == '|' && !quoted)
            {
                out.add(cur.toString().trim());
                cur.setLength(0);
            }
            else
            {
                cur.append(c);
            }
        }
        out.add(cur.toString().trim());
        return out;
    }


    /**
     * Drops every column of a block whose name the predicate accepts, with its cell in every row.
     *
     * @param aText
     *            the scenario text
     * @param aDataset
     *            the block's dataset
     * @param aColumn
     *            which columns (by name as written)
     * @return the edited text, or null when the block is missing or no column matched
     */
    public static @Nullable String drop(String aText, String aDataset, Predicate<String> aColumn)
    {
        List<String> lines = lines(aText);
        Block b = block(lines, aDataset);
        if (b == null)
        {
            return null;
        }
        List<String> names = columns(lines, b);
        List<Integer> idx = new ArrayList<>();
        for (int k = 0; k < names.size(); k++)
        {
            if (aColumn.test(names.get(k)))
            {
                idx.add(k);
            }
        }
        if (idx.isEmpty())
        {
            return null;
        }
        for (int r : b.rows())
        {
            String row = lines.get(r);
            if (row.trim().equals(ALL_MISSING))
            {
                continue;
            }
            List<String> cells = cells(row);
            List<String> keep = new ArrayList<>();
            for (int k = 0; k < cells.size(); k++)
            {
                if (!idx.contains(k))
                {
                    keep.add(cells.get(k));
                }
            }
            lines.set(r, String.join(" | ", keep));
        }
        for (int k = idx.size() - 1; k >= 0; k--)
        {
            lines.remove((int) b.cols().get(idx.get(k)));
        }
        return String.join("\n", lines);
    }


    /**
     * Adds a column to a block, after its last {@code col} line, with one value in every row.
     *
     * @param aText
     *            the scenario text
     * @param aDataset
     *            the block's dataset
     * @param aColLine
     *            the column's {@code col} line ({@code col NAME type=Char})
     * @param aValue
     *            the cell written in every data row (the all-missing row stays {@code .})
     * @return the edited text, or null when the block is missing or already has the column
     */
    public static @Nullable String add(String aText, String aDataset, String aColLine,
            String aValue)
    {
        List<String> lines = lines(aText);
        Block b = block(lines, aDataset);
        String name = colName(aColLine);
        if (b == null || columns(lines, b).stream().anyMatch(n -> n.equalsIgnoreCase(name)))
        {
            return null;
        }
        for (int r : b.rows())
        {
            String row = lines.get(r);
            if (!row.trim().equals(ALL_MISSING))
            {
                lines.set(r, row.stripTrailing() + " | " + aValue);
            }
        }
        int at = b.cols().isEmpty() ? b.header() + 1 : b.cols().getLast() + 1;
        lines.add(at, aColLine);
        return String.join("\n", lines);
    }


    /**
     * Adds a column to a block, after its last {@code col} line, with a value per data row (the
     * values cycled; the all-missing row stays {@code .}).
     *
     * @param aText
     *            the scenario text
     * @param aDataset
     *            the block's dataset
     * @param aColLine
     *            the column's {@code col} line
     * @param aValues
     *            the cells, the n-th data row taking {@code aValues[n mod size]}
     * @return the edited text, or null when the block is missing or already has the column
     */
    public static @Nullable String addEach(String aText, String aDataset, String aColLine,
            List<String> aValues)
    {
        List<String> lines = lines(aText);
        Block b = block(lines, aDataset);
        String name = colName(aColLine);
        if (b == null || aValues.isEmpty()
                || columns(lines, b).stream().anyMatch(n -> n.equalsIgnoreCase(name)))
        {
            return null;
        }
        for (int n = 0; n < b.rows().size(); n++)
        {
            int r = b.rows().get(n);
            String row = lines.get(r);
            if (!row.trim().equals(ALL_MISSING))
            {
                lines.set(r, row.stripTrailing() + " | " + aValues.get(n % aValues.size()));
            }
        }
        int at = b.cols().isEmpty() ? b.header() + 1 : b.cols().getLast() + 1;
        lines.add(at, aColLine);
        return String.join("\n", lines);
    }


    /**
     * Sets one column's cell in the given data rows of a block.
     *
     * @param aText
     *            the scenario text
     * @param aDataset
     *            the block's dataset
     * @param aColumn
     *            the column name
     * @param aValue
     *            the new cell
     * @param aRows
     *            1-based data-row numbers; empty for every row
     * @return the edited text, or null when the block or the column is missing, a row number is out
     *         of range, or nothing changed
     */
    public static @Nullable String set(String aText, String aDataset, String aColumn, String aValue,
            List<Integer> aRows)
    {
        List<String> lines = lines(aText);
        Block b = block(lines, aDataset);
        if (b == null)
        {
            return null;
        }
        int col = -1;
        List<String> names = columns(lines, b);
        for (int k = 0; k < names.size(); k++)
        {
            if (names.get(k).equalsIgnoreCase(aColumn))
            {
                col = k;
            }
        }
        if (col < 0 || aRows.stream().anyMatch(r -> r < 1 || r > b.rows().size()))
        {
            return null;
        }
        boolean changed = false;
        for (int n = 1; n <= b.rows().size(); n++)
        {
            if (!aRows.isEmpty() && !aRows.contains(n))
            {
                continue;
            }
            int line = b.rows().get(n - 1);
            List<String> cells = cells(lines.get(line));
            if (lines.get(line).trim().equals(ALL_MISSING))
            {
                cells = new ArrayList<>(java.util.Collections.nCopies(names.size(), ALL_MISSING));
            }
            if (col < cells.size() && !cells.get(col).equals(aValue))
            {
                cells.set(col, aValue);
                lines.set(line, String.join(" | ", cells));
                changed = true;
            }
        }
        return changed ? String.join("\n", lines) : null;
    }


    /**
     * The scenario's primary dataset: the {@code domain=} of its {@code #test} line.
     *
     * @param aText
     *            the scenario text
     * @return the dataset name, or null when the prelude names none
     */
    public static @Nullable String primary(String aText)
    {
        for (String l : lines(aText))
        {
            if (l.startsWith("#test "))
            {
                for (String f : l.split("\\s+", -1))
                {
                    if (f.toLowerCase(Locale.ROOT).startsWith("domain="))
                    {
                        return f.substring("domain=".length());
                    }
                }
            }
        }
        return null;
    }
}
