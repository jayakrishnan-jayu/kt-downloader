package download


sealed class Result<out T, out E> {
    data class Ok<T>(val value: T) : Result<T, Nothing>()
    data class Err<E>(val error: E) : Result<Nothing, E>()
}

typealias Ok<T> = Result.Ok<T>
typealias Err<E> = Result.Err<E>
//
//fun <T> Ok(value: T): Result<T, Nothing> = Result.Ok(value)
//fun <E> Err(error: E): Result<Nothing, E> = Result.Err(error)