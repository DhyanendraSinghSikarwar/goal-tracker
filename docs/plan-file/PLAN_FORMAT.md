# How to write a plan file for Goal Tracker

A plan file is a plain text file that ends in `.md`. It lists goals, and if you like, the hours of your day. A person can write it, or an assistant such as Claude can write it from a course outline or any notes.

## Rules for whoever writes the file

1. Start each goal with `## Goal: ` and its name, or `## Habit: ` for something with no end, such as a daily walk.
2. Under it, put one fact a line, as `- Name: value`, with the names from the table below.
3. Ask when the number of sessions, their length or the days aren't known. Don't guess. The app also asks for these three when they are missing.
4. List the sessions under `### Sessions`, numbered, in the order to do them. This part is optional.
5. Give the file back as one block, with nothing before or after it.

## Facts about a goal

| Name | Example | Needed? |
| --- | --- | --- |
| Sessions | `24` | Yes, unless they are listed. Not for a habit |
| Length | `45 min`, `1 h 30 min`, `2 hours` | Yes |
| Days | `Mon, Wed, Fri`, `Mon to Fri`, `weekends`, `daily`, or `3 a week` to let the app choose | Yes |
| Time | `6:15 PM`, `morning`, `afternoon`, `evening`, or `Mon, Wed 6:15 PM; Sat 4 PM` | No. The app finds a free time |
| Start | `4 Jan 2027` | No. It starts today |
| Done already | `5` | No |
| Needed for | `Ready for the exam` | No. Goals with the same words here share one date |
| Backup | `15 min at 9 PM` | No. What to do on a bad day |
| Extra sessions | `Sat 11 AM, Sun 10 AM until 12 Jan 2027` | No. More sessions a week for a while, on top of the usual days. The last day is included |
| Where | `the library, second floor` or `[Course page](https://example.org/spanish)` | No. Where the sessions are done. Shown on the day, on the session and in the alert |
| Practise from | `[Exercise book](https://example.org/book)` | No. Shown with every session of the goal |

Write dates like `4 Jan 2027`. The app refuses `04/01/2027`, because it can mean two different days.

A listed session that is already done can be ticked: `- [x] First class`.

## Where a session is done, and what to open

`Where` names the place: a room, a tutor, a folder or a web page. `Practise from` names what to open there. Both are written in the same way. In the facts of a goal they count for all its sessions. For one session, write them on the next lines, a little to the right and without a dash. A session with its own `Where` doesn't show the one of the goal.

```
### Sessions
1. Order food
   Where: [Course page, unit 3](https://example.org/unit3)
   Practise from: [Menu words](https://example.org/menu); page 12 of the course book
2. Ask the way
```

Put `; ` between two places. `[Name](https://…)` becomes a link that opens on a tap. Words without a link are shown as they are. Write a space in an address as `%20`. `Learn from` and `Study from` mean the same.

## Hours of the day

`## My day` holds the hours that study must stay out of. Use any name for a line, except the ones in this list, which have a meaning of their own.

- `Sleep: 10:30 PM to 6:30 AM`
- `Office: Mon to Fri, 9 AM to 5 PM`, or any other name, such as College or Travel
- `Free time: 2 hours`, the time a day that stays free when the app picks times
- `Alert: 10 min`, how long before a session to alert you
- `Days off: 1 Jan 2027, 5 Apr 2027`, days without any session
- `Holidays: Telangana`, the list of public holidays to use: `Telangana`, `India` for the three national days, or `none`. Without this line the app uses the list that is chosen in it, and that is Telangana at first. Own dates can follow, with a name if you like: `Holidays: India; 14 Jan 2027 Harvest festival; 15 Jan 2027`
- `Holidays follow: Saturday` or `Sunday`. A holiday from Monday to Friday has the hours and the sessions of that day

In the app, any day can be made a holiday, and any holiday can be taken out. A new version of the file keeps those changes.

## Changing a plan later

Keep the names of the goals the same. The app matches goals by name, so your progress stays. When you do rename a goal, and its sessions or its days and times are the same, the app asks whether it goes on from the old one. Sessions that are done keep their mark by their title, even when their number changes.

The hours in `## My day` are read again too. The app takes the ones that changed in the file, keeps the ones you changed in the app, and shows both before you use the new version.

## Example

See `template.md`, next to this file.
