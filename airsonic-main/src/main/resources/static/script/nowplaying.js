/*
 * Highlights the current song of the play queue in the song tables of the pages.
 *
 * The play queue reports its current song with NowPlaying.set(id). Rows that show that song get the
 * class currently-playing, whichever page or player action brought them there:
 * - rows with data-song-id="id" (static tables),
 * - rows of DataTables marked with data-song-rows="path", the path of the song's id in the row data
 *   (e.g. "id" or "mediaFile.id"). They are marked again whenever the table draws its rows.
 */
(function () {
    "use strict";

    var current = null;

    function mark(row, playing) {
        row.classList.toggle("currently-playing", playing);
        if (playing) {
            row.setAttribute("aria-current", "true");
        } else {
            row.removeAttribute("aria-current");
        }
    }

    function isCurrent(id) {
        return current !== null && id !== null && id !== undefined && Number(id) === current;
    }

    function markStaticRows(root) {
        root.querySelectorAll("tr[data-song-id]").forEach(function (row) {
            mark(row, isCurrent(row.dataset.songId));
        });
    }

    function markDataTable(table) {
        var $ = window.jQuery;
        if (!$.fn.dataTable || !$.fn.dataTable.isDataTable(table)) {
            return;
        }
        var idOf = $.fn.dataTable.util.get(table.dataset.songRows);
        $(table).DataTable().rows({page: "current"}).every(function () {
            var node = this.node();
            if (node) {
                mark(node, isCurrent(idOf(this.data())));
            }
        });
    }

    window.jQuery(document).on("draw.dt", function (event) {
        if (event.target.matches && event.target.matches("table[data-song-rows]")) {
            markDataTable(event.target);
        }
    });

    // a page was shown in a region; the event does not bubble, so catch it on its way down
    document.addEventListener("shell:load", function (event) {
        markStaticRows(event.target);
    }, true);

    window.NowPlaying = {
        /** Sets the id of the current song, or null when there is none. */
        set: function (id) {
            current = id === null || id === undefined ? null : Number(id);
            markStaticRows(document);
            document.querySelectorAll("table[data-song-rows]").forEach(markDataTable);
        }
    };
})();
