import { useEffect, useState, useCallback } from 'react'
import { Link } from 'react-router-dom'
import { studentService, recommendationService } from '../../services/apiService'
import MatchScoreBadge from '../../components/shared/MatchScoreBadge'
import LoadingSpinner from '../../components/shared/LoadingSpinner'
import EmptyState from '../../components/shared/EmptyState'

const JOB_TYPES = ['All', 'Full-time', 'Internship', 'Part-time', 'Contract']

export default function JobListPage() {
  const [jobs, setJobs]       = useState([])  // raw API results (all active jobs)
  const [loading, setLoading] = useState(true)
  const [error, setError]     = useState('')
  const [keyword, setKeyword] = useState('')
  const [search, setSearch]   = useState('')
  const [jobType, setJobType] = useState('All')
  const [page, setPage]       = useState(0)
  const PAGE_SIZE = 12

  // BUG-1 FIX: previously only called getMyRecommendations(), which returns []
  // for students without a profile, making the entire job board empty.
  // Now we fetch ALL active jobs first, then overlay match scores from the
  // recommendation service (which may return [] if no profile exists — that's OK).
  const fetchJobs = useCallback(() => {
    return Promise.allSettled([
      studentService.getJobs({ size: 200, sort: 'createdAt,desc' }),
      recommendationService.getMyRecommendations(),
    ])
  }, [])

  useEffect(() => {
    let ignore = false
    fetchJobs()
      .then(([jobsRes, recsRes]) => {
        if (!ignore) {
          // Build a map of jobId -> matchScore from recommendations
          const scoreMap = {}
          if (recsRes.status === 'fulfilled') {
            ;(recsRes.value.data ?? []).forEach(r => {
              scoreMap[r.jobId] = { matchScore: r.matchScore, matchLabel: r.matchLabel }
            })
          }

          // B-02 FIX: Store ALL fetched jobs in state — do NOT apply the keyword search
          // filter here. The effect was previously baking the search into the jobs array,
          // so clearing search didn't restore all jobs (effect wouldn't re-run because
          // fetchJobs is stable). Now search is applied at render time below.
          let results = []
          if (recsRes.status === 'fulfilled' && recsRes.value.data?.length > 0) {
            results = recsRes.value.data ?? []
          } else if (jobsRes.status === 'fulfilled') {
            results = (jobsRes.value.data?.content ?? []).map(j => ({
              ...j,
              jobId: j.id,
              matchScore: scoreMap[j.id]?.matchScore ?? 0,
              matchLabel: scoreMap[j.id]?.matchLabel ?? '',
            }))
          }

          if (recsRes.status === 'rejected' && jobsRes.status === 'rejected') {
            setError('Failed to load job postings. Please refresh and try again.')
          } else {
            setError('')
          }
          setJobs(results)
          setLoading(false)
        }
      })
    return () => { ignore = true }
  }, [fetchJobs])  // B-02 FIX: removed `search` dependency — search filters at render time

  const handleSearch = (e) => { e.preventDefault(); setSearch(keyword); setPage(0) }

  // BUG-24 FIX: reset page whenever the type filter changes so we don't
  // end up on a page that doesn't exist for the filtered result set.
  const handleJobTypeChange = (type) => { setJobType(type); setPage(0) }

  // B-02 FIX: apply search AND type filter at render time against the full raw jobs list
  const searchFiltered = search
    ? jobs.filter(j => {
        const q = search.toLowerCase()
        return (j.title && j.title.toLowerCase().includes(q)) ||
               (j.companyName && j.companyName.toLowerCase().includes(q)) ||
               (j.requiredSkills && j.requiredSkills.toLowerCase().includes(q))
      })
    : jobs
  const filtered = jobType === 'All' ? searchFiltered : searchFiltered.filter(j => j.jobType === jobType)
  const filteredTotal = filtered.length
  const paginated = filtered.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE)

  return (
    <div className="page-container space-y-6">
      <div>
        <h1 className="text-h2">Browse Jobs</h1>
        <p className="text-sm text-slate-500 mt-1">{filteredTotal} open position{filteredTotal !== 1 ? 's' : ''} matched to your skills</p>
      </div>

      {error && (
        <div className="px-4 py-3 bg-rose-50 border border-rose-200 rounded-btn text-sm text-rose-700">
          {error}
        </div>
      )}

      {/* Search + filter bar */}
      <div className="flex flex-col sm:flex-row gap-3">
        <form onSubmit={handleSearch} className="flex gap-2 flex-1">
          <input
            className="input flex-1"
            placeholder="Search by title, company, or skill…"
            value={keyword}
            onChange={e => setKeyword(e.target.value)}
          />
          <button type="submit" className="btn-primary px-4 shrink-0">Search</button>
        </form>
        <div className="flex gap-1 overflow-x-auto pb-1">
          {JOB_TYPES.map(t => (
            <button key={t} onClick={() => handleJobTypeChange(t)}
              className={`px-3 py-1.5 rounded-btn text-xs font-medium whitespace-nowrap transition-colors ${
                jobType === t
                  ? 'bg-primary text-white'
                  : 'bg-white text-slate-600 border border-slate-200 hover:border-primary/40'
              }`}>
              {t}
            </button>
          ))}
        </div>
      </div>

      {/* Results */}
      {loading ? <LoadingSpinner text="Loading jobs…" /> : filtered.length === 0 ? (
        <EmptyState
          icon="🔍"
          title="No jobs found"
          description={search ? `No results for "${search}". Try a different keyword or clear the search.` : 'No active job postings at the moment. Check back soon.'}
          action={search && <button onClick={() => { setSearch(''); setKeyword(''); setPage(0) }} className="btn-secondary text-sm">Clear search</button>}
        />
      ) : (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
          {paginated.map(job => (
            <JobCard key={job.jobId} job={job} />
          ))}
        </div>
      )}

      {/* Pagination */}
      {filteredTotal > PAGE_SIZE && (
        <div className="flex items-center justify-center gap-2 pt-2">
          <button onClick={() => setPage(p => Math.max(0, p - 1))} disabled={page === 0}
            className="btn-secondary text-sm disabled:opacity-40">← Prev</button>
          <span className="text-sm text-slate-500">Page {page + 1} of {Math.ceil(filteredTotal / PAGE_SIZE)}</span>
          <button onClick={() => setPage(p => p + 1)} disabled={(page + 1) * PAGE_SIZE >= filteredTotal}
            className="btn-secondary text-sm disabled:opacity-40">Next →</button>
        </div>
      )}
    </div>
  )
}

function JobCard({ job }) {
  const skills = (job.requiredSkills ?? '').split(',').map(s => s.trim()).filter(Boolean)

  return (
    <Link to={`/student/jobs/${job.jobId}`}
      className="card hover:shadow-card-md hover:-translate-y-0.5 transition-all duration-200 flex flex-col relative overflow-hidden">
      
      {job.matchScore > 0 && (
        <div className="absolute top-0 right-0">
           <MatchScoreBadge score={job.matchScore} />
        </div>
      )}

      <div className="flex-1 mt-2">
        <div className="flex items-start justify-between gap-2 mb-2">
          <div className="w-10 h-10 bg-primary-100 rounded-lg flex items-center justify-center shrink-0">
            <span className="text-primary font-bold text-sm">
              {job.companyName?.charAt(0) ?? '?'}
            </span>
          </div>
          <span className={`text-xs px-2 py-0.5 rounded-full font-medium ${
            job.jobType === 'Full-time' ? 'bg-indigo-100 text-indigo-700' :
            job.jobType === 'Internship' ? 'bg-amber-100 text-amber-700' :
            'bg-slate-100 text-slate-600'
          }`}>{job.jobType ?? 'Full-time'}</span>
        </div>

        <h3 className="font-semibold text-sm text-neutral-dark leading-snug">{job.title}</h3>
        <p className="text-xs text-slate-500 mt-0.5">{job.companyName}</p>

        {job.location && (
          <p className="text-xs text-slate-400 mt-2 flex items-center gap-1">
            <span>📍</span> {job.location} {job.remote && '· Remote'}
          </p>
        )}
        {job.salaryRange && (
          <p className="text-xs text-slate-400 flex items-center gap-1 mt-0.5">
            <span>💰</span> {job.salaryRange}
          </p>
        )}

        {skills.length > 0 && (
          <div className="flex flex-wrap gap-1 mt-3">
            {skills.slice(0, 4).map(s => (
              <span key={s} className="text-xs bg-slate-100 text-slate-600 px-2 py-0.5 rounded">{s}</span>
            ))}
            {skills.length > 4 && <span className="text-xs text-slate-400">+{skills.length - 4}</span>}
          </div>
        )}
      </div>

      <div className="mt-4 pt-3 border-t border-slate-100 flex items-center justify-between">
        {job.applicationDeadline && (
          <p className="text-xs text-slate-400">Due {new Date(`${String(job.applicationDeadline).split('T')[0]}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })}</p>
        )}
        <span className="text-xs text-primary font-medium ml-auto">View details →</span>
      </div>
    </Link>
  )
}
