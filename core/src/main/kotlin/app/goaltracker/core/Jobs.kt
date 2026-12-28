package app.goaltracker.core

import java.time.LocalDate

enum class JobStage(val label: String) { PLANNED("To apply"), APPLIED("Applied"), ROUNDS("Interviews"), OFFER("Offer"), OVER("Over") }

/** One interview. [asked] holds the questions, one on each line. */
data class JobRound(val name: String, val date: LocalDate? = null, val asked: String = "", val note: String = "") {
    val questions: List<String> get() = asked.lines().map { it.trim().removePrefix("-").trim() }.filter { it.isNotEmpty() }
}

/** One application. [date] is the day of the last step. */
data class Job(val id: Int, val company: String, val role: String = "", val stage: JobStage = JobStage.APPLIED, val date: LocalDate, val note: String = "", val rounds: List<JobRound> = emptyList())

object Jobs {
    /** What is still open first, the next interview on top, then the newest. */
    fun sorted(state: AppState, today: LocalDate): List<Job> = state.jobs.sortedWith(compareBy<Job>({ it.stage == JobStage.OVER }, { next(it, today)?.date ?: LocalDate.MAX }).thenByDescending { it.date }.thenBy { it.company.lowercase() })

    /** The next interview with a date. */
    fun next(job: Job, today: LocalDate): JobRound? = if (job.stage == JobStage.OVER) null else job.rounds.filter { it.date != null && it.date >= today }.minByOrNull { it.date!! }

    /** The interviews of one day. */
    fun on(state: AppState, date: LocalDate): List<Pair<Job, JobRound>> = state.jobs.filter { it.stage != JobStage.OVER }.flatMap { j -> j.rounds.filter { it.date == date }.map { j to it } }

    fun save(state: AppState, job: Job): AppState {
        val j = job.copy(company = job.company.trim(), role = job.role.trim(), note = job.note.trim())
        return if (state.jobs.any { it.id == j.id }) state.copy(jobs = state.jobs.map { if (it.id == j.id) j else it }) else state.copy(jobs = state.jobs + j.copy(id = state.nextId), nextId = state.nextId + 1)
    }

    fun remove(state: AppState, id: Int): AppState = state.copy(jobs = state.jobs.filter { it.id != id })

    /** Saves a round, a new one when [index] is null. An interview moves the application on from "Applied". */
    fun round(state: AppState, id: Int, index: Int?, r: JobRound?, today: LocalDate): AppState = state.copy(jobs = state.jobs.map { j ->
        if (j.id != id) j else {
            val l = when { r == null -> j.rounds.filterIndexed { i, _ -> i != index }; index == null -> j.rounds + r; else -> j.rounds.mapIndexed { i, x -> if (i == index) r else x } }
            j.copy(rounds = l, stage = if (r != null && j.stage < JobStage.ROUNDS) JobStage.ROUNDS else j.stage, date = if (index == null) today else j.date)
        }
    })

    fun questions(jobs: List<Job>): Int = jobs.sumOf { j -> j.rounds.sumOf { it.questions.size } }

    /** Every question that was asked, as text for a tutor or an assistant. */
    fun text(jobs: List<Job>): String = buildString {
        append("# Questions I was asked in interviews\n")
        for (j in jobs) for (r in j.rounds) if (r.questions.isNotEmpty()) {
            append("\n## ${listOf(j.company, j.role).filter { it.isNotEmpty() }.joinToString(", ")}: ${r.name}${r.date?.let { ", $it" } ?: ""}\n")
            r.questions.forEach { append("- $it\n") }
            if (r.note.isNotBlank()) append("How it went: ${r.note.trim()}\n")
        }
    }
}
