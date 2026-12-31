import { useEffect, useState, useCallback } from 'react'
import { Link } from 'react-router-dom'
import { studentService } from '../../services/apiService'
import StatusBadge from '../../components/shared/StatusBadge'
import MatchScoreBadge from '../../components/shared/MatchScoreBadge'
import LoadingSpinner from '../../components/shared/LoadingSpinner'
import EmptyState from '../../components/shared/EmptyState'

const STATUS_FILTERS = ['All', 'APPLIED', 'UNDER_REVIEW', 'SHORTLISTED', 'OFFERED', 'PLACED', 'REJECTED']

export default function MyApplicationsPage() {
  const [apps, setApps]       = useState([])
  const [total, setTotal]     = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError]     = useState('')
  const [filter, setFilter]   = useState('All')
  const [page, setPage]       = useState(0)
  const PAGE_SIZE = 10

  // Fetch full application list once so status filtering and pagination stay consistent across pages.
  const fetchApps = useCallback(() => {
    return studentService.getApplications({ page: 0, size: 200, sort: 'appliedAt,desc' })
  }, [])

  useEffect(() => {
    let ignore = false
    fetchApps()
      .then(({ data }) => {
        if (!ignore) {
          setApps(data.content ?? [])
          setTotal(data.totalElements ?? 0)
          setLoading(false)
        }
      })
      .catch(() => {
        if (!ignore) {
          setApps([])
          setError('Failed to load your applications. Please refresh and try again.')
          setLoading(false)
        }
      })
    return () => { ignore = true }
  }, [fetchApps])

  const filtered = filter === 'All' ? apps : apps.filter(a => a.status === filter)
  const displayTotal = filter === 'All' ? total : filtered.length
  const paginated = filtered.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE)

  return (
    <div className="page-container space-y-6">
      <div>
        <h1 className="text-h2">My Applications</h1>
        <p className="text-sm text-slate-500 mt-1">{total} application{total !== 1 ? 's' : ''} total</p>
      </div>

      {error && (
        <div className="px-4 py-3 bg-rose-50 border border-rose-200 rounded-btn text-sm text-rose-700">
          {error}
        </div>
      )}

      {/* Status filter */}
      <div className="flex gap-2 overflow-x-auto pb-1">
        {STATUS_FILTERS.map(s => (
          <button key={s} onClick={() => { setFilter(s); setPage(0) }}
            className={`px-3 py-1.5 rounded-btn text-xs font-medium whitespace-nowrap transition-colors ${
              filter === s
                ? 'bg-primary text-white'
                : 'bg-white text-slate-600 border border-slate-200 hover:border-primary/40'
            }`}>
            {/* BUG-H FIX: .replace('_',' ') only fixes the first underscore; use replaceAll */}
            {s === 'All' ? 'All' : s.replaceAll('_', ' ')}
          </button>
        ))}
      </div>

      {loading ? <LoadingSpinner text="Loading applications…" /> :
       filtered.length === 0 ? (
        <EmptyState
          icon="📋"
          title={filter === 'All' ? "No applications yet" : `No ${filter.replaceAll('_', ' ').toLowerCase()} applications`}
          description={filter === 'All' ? "You haven't applied to any jobs yet. Explore open roles to get started." : "No applications match this filter."}
          action={filter === 'All' && <Link to="/student/jobs" className="btn-primary text-sm">Browse open jobs</Link>}
        />
      ) : (
        <div className="space-y-3">
          {paginated.map(app => (
            <ApplicationRow key={app.id} app={app} />
          ))}
        </div>
      )}

      {displayTotal > PAGE_SIZE && (
        <div className="flex items-center justify-center gap-2">
          <button onClick={() => setPage(p => Math.max(0, p - 1))} disabled={page === 0}
            className="btn-secondary text-sm disabled:opacity-40">← Prev</button>
          <span className="text-sm text-slate-500">Page {page + 1} of {Math.ceil(displayTotal / PAGE_SIZE)}</span>
          <button onClick={() => setPage(p => p + 1)} disabled={(page + 1) * PAGE_SIZE >= displayTotal}
            className="btn-secondary text-sm disabled:opacity-40">Next →</button>
        </div>
      )}
    </div>
  )
}

function ApplicationRow({ app }) {
  return (
    <div className="card flex flex-col sm:flex-row sm:items-center gap-4">
      <div className="flex items-center gap-3 flex-1 min-w-0">
        <div className="w-10 h-10 bg-primary-100 rounded-lg flex items-center justify-center shrink-0">
          <span className="text-primary font-bold text-sm">
            {app.job?.companyName?.charAt(0) ?? '?'}
          </span>
        </div>
        <div className="min-w-0 flex-1">
          <p className="font-semibold text-sm text-neutral-dark truncate">{app.job?.title}</p>
          <p className="text-xs text-slate-500">{app.job?.companyName}</p>
          <p className="text-xs text-slate-400 mt-0.5">
            Applied {new Date(app.appliedAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' })}
          </p>
        </div>
      </div>

      <div className="flex items-center gap-3 shrink-0">
        {app.skillMatchScore != null && (
          <MatchScoreBadge score={app.skillMatchScore} />
        )}
        <StatusBadge status={app.status} />
      </div>
    </div>
  )
}
