package qbittorrent.exporter

import cats.effect.std.Supervisor
import cats.effect.syntax.all.*
import cats.effect.{Deferred, Outcome, Ref, Temporal}
import cats.syntax.all.*

import java.util.concurrent.CancellationException
import scala.concurrent.duration.FiniteDuration

object SingleFlight:

  /** Returns an effect that runs `work` at most once at a time: callers arriving while it is running wait
    * for, and share, its result.
    *
    * The work runs on a fiber of the supervisor, so a caller giving up does not affect the others. It is
    * cancelled after `limit`, so that a hung run cannot block later callers for good.
    */
  def apply[F[_]: Temporal, A](supervisor: Supervisor[F], limit: FiniteDuration)(work: F[A]): F[F[A]] =
    Ref[F].of(Option.empty[Deferred[F, Either[Throwable, A]]]).map { running =>
      Temporal[F].uncancelable { poll =>
        Deferred[F, Either[Throwable, A]].flatMap { fresh =>
          val run = work.timeout(limit).guaranteeCase { outcome =>
            val result: F[Either[Throwable, A]] = outcome match
              case Outcome.Succeeded(value) => value.map(Right(_))
              case Outcome.Errored(error)   => Left(error).pure[F]
              case Outcome.Canceled()       => Left(new CancellationException("Cancelled")).pure[F]
            result.flatMap(r => running.set(None) *> fresh.complete(r).void)
          }

          running
            .modify {
              case current @ Some(inFlight) => current     -> inFlight.pure[F]
              case None                     => Some(fresh) -> supervisor.supervise(run).as(fresh)
            }
            .flatten
            .flatMap(shared => poll(shared.get).rethrow)
        }
      }
    }
